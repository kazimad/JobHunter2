package com.jobhunter2.extraction

import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.TimeSource

/** One task for the LLM: at most two calls with one time limit. Counts calls, tokens and time of both. */
internal class LlmSession(
    private val llm: LlmClient,
    private val promptVersion: String,
    private val timeLimit: Duration,
    private val timeSource: TimeSource,
) {
    private val started = timeSource.markNow()
    private var calls = 0
    private var usage = TokenUsage.NONE
    private var lastError: FailureReason? = null

    val canRepeat: Boolean get() = calls < MAX_CALLS

    /** [parse] returns null when the answer breaks the schema. */
    suspend fun <T : Any> ask(request: LlmRequest, parse: (String) -> T?): Attempt<T> {
        check(canRepeat) { "All calls are used" }
        calls++
        val reply =
            withTimeoutOrNull(timeLimit - started.elapsedNow()) { llm.ask(request) }
                ?: LlmReply.Failure(FailureReason.TIMEOUT)
        usage += reply.usage
        val attempt =
            when (reply) {
                is LlmReply.Failure -> Attempt.Failed(reply.reason)
                is LlmReply.Answer -> parse(reply.json)?.let { Attempt.Parsed(it) } ?: Attempt.BROKEN
            }
        lastError = (attempt as? Attempt.Failed)?.reason
        return attempt
    }

    fun record() =
        LlmRecord(
            model = llm.model,
            promptVersion = promptVersion,
            calls = calls,
            inputTokens = usage.input,
            outputTokens = usage.output,
            costUsd = llm.price.costOf(usage),
            durationMs = started.elapsedNow().inWholeMilliseconds,
            error = lastError,
        )

    private companion object {
        const val MAX_CALLS = 2
    }
}

internal sealed interface Attempt<out T> {
    data class Parsed<T>(
        val answer: T,
    ) : Attempt<T>

    data class Failed(
        val reason: FailureReason,
    ) : Attempt<Nothing>

    companion object {
        val BROKEN = Failed(FailureReason.BROKEN_ANSWER)
    }
}
