package com.jobhunter2.extraction

import com.anthropic.client.AnthropicClientAsync
import com.anthropic.client.okhttp.AnthropicOkHttpClientAsync
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicException
import com.anthropic.errors.AnthropicInvalidDataException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicRetryableException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import com.fasterxml.jackson.databind.ObjectMapper
import kotlinx.coroutines.future.await
import kotlinx.serialization.json.JsonObject
import java.time.Duration

/** Candidates for the server (ADR-005). List prices of 2026-12-23; Haiku costs more for prompts over 100,000 tokens. */
enum class ClaudeModel(
    val id: String,
    val price: LlmPrice,
) {
    HAIKU("claude-haiku-5-5", LlmPrice(input = 0.10, output = 0.50)),
    SONNET("claude-sonnet-5-6", LlmPrice(input = 2.0, output = 10.0)),
    OPUS("claude-opus-5-6", LlmPrice(input = 4.0, output = 20.0)),
}

/** The model that users get. The quality check in CI is about this one (ADR-030). */
val SERVER_MODEL = ClaudeModel.SONNET

class ClaudeClient internal constructor(
    private val claude: ClaudeModel,
    private val api: AnthropicClientAsync,
) : LlmClient,
    AutoCloseable {
    override val model: String get() = claude.id
    override val price: LlmPrice get() = claude.price

    override suspend fun ask(request: LlmRequest): LlmReply =
        try {
            api
                .messages()
                .create(request.toParams())
                .await()
                .toReply()
        } catch (e: AnthropicException) {
            LlmReply.Failure(e.toReason())
        }

    override fun close() = api.close()

    private fun LlmRequest.toParams(): MessageCreateParams =
        MessageCreateParams
            .builder()
            .model(claude.id)
            .maxTokens(MAX_TOKENS)
            .system(instructions)
            .addUserMessage(text)
            .outputConfig(
                OutputConfig
                    .builder()
                    .effort(EFFORT)
                    .format(JsonOutputFormat.builder().schema(schema.toSdkSchema()).build())
                    .build(),
            ).build()

    companion object {
        /** Thinking counts too. The answer itself is about 500 tokens. */
        private const val MAX_TOKENS = 8_000L
        private val EFFORT = OutputConfig.Effort.MEDIUM

        /** What changes the answers, but is not in the request. */
        val SETTINGS = "effort $EFFORT, at most $MAX_TOKENS tokens"
        private val REQUEST_TIMEOUT = Duration.ofSeconds(60)

        /** Takes the key from the environment (`ANTHROPIC_API_KEY`). The key never appears in code or config files. */
        fun fromEnv(model: ClaudeModel): ClaudeClient =
            ClaudeClient(
                model,
                AnthropicOkHttpClientAsync
                    .builder()
                    .fromEnv()
                    .timeout(REQUEST_TIMEOUT)
                    .build(),
            )
    }
}

private fun Message.toReply(): LlmReply {
    val usage = TokenUsage(input = usage().inputTokens(), output = usage().outputTokens())
    // Thinking blocks come first, so the answer is the last text block.
    val json = content().lastOrNull { it.isText() }?.asText()?.text()
    return when (stopReason().orElse(null)) {
        StopReason.END_TURN -> {
            if (json == null) {
                LlmReply.Failure(FailureReason.BROKEN_ANSWER, usage)
            } else {
                LlmReply.Answer(json, usage)
            }
        }

        StopReason.REFUSAL -> {
            LlmReply.Failure(FailureReason.REFUSED, usage)
        }

        StopReason.MAX_TOKENS, StopReason.MODEL_CONTEXT_WINDOW_EXCEEDED -> {
            LlmReply.Failure(FailureReason.TRUNCATED, usage)
        }

        // Includes `schema_enforcement_failed`: a repeat can help.
        else -> {
            LlmReply.Failure(FailureReason.BROKEN_ANSWER, usage)
        }
    }
}

private fun AnthropicException.toReason(): FailureReason =
    when (this) {
        is AnthropicServiceException -> {
            if (statusCode() in TEMPORARY_ERRORS || statusCode() >= 500) {
                FailureReason.UNAVAILABLE
            } else {
                FailureReason.REJECTED_REQUEST
            }
        }

        is AnthropicIoException, is AnthropicRetryableException -> {
            FailureReason.UNAVAILABLE
        }

        is AnthropicInvalidDataException -> {
            FailureReason.BROKEN_ANSWER
        }

        // No credentials, for example.
        else -> {
            FailureReason.REJECTED_REQUEST
        }
    }

/** 408 request timeout, 409 conflict, 429 rate limit. */
private val TEMPORARY_ERRORS = setOf(408, 409, 429)

private val mapper = ObjectMapper()

private fun JsonObject.toSdkSchema(): JsonOutputFormat.Schema =
    JsonOutputFormat.Schema
        .builder()
        .apply {
            this@toSdkSchema.forEach { (name, value) ->
                putAdditionalProperty(name, JsonValue.from(mapper.readTree(value.toString())))
            }
        }.build()
