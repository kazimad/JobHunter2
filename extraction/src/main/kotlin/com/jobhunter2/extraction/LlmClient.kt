package com.jobhunter2.extraction

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** The only door to an LLM provider (ADR-005). The code above it does not know which provider answers. */
interface LlmClient {
    /** The exact model id. It goes into the record of every analysis. */
    val model: String
    val price: LlmPrice

    /** Expected problems come back as [LlmReply.Failure], not as exceptions. */
    suspend fun ask(request: LlmRequest): LlmReply
}

/** [instructions] are ours and trusted. [text] comes from strangers: a client must never mix the two. */
data class LlmRequest(
    val instructions: String,
    val text: String,
    val schema: JsonObject,
)

sealed interface LlmReply {
    val usage: TokenUsage

    data class Answer(
        val json: String,
        override val usage: TokenUsage,
    ) : LlmReply

    data class Failure(
        val reason: FailureReason,
        override val usage: TokenUsage = TokenUsage.NONE,
    ) : LlmReply
}

/** A closed list instead of exception messages: those can quote the vacancy text (FR-16). */
@Serializable
enum class FailureReason {
    @SerialName("timeout")
    TIMEOUT,

    /** Network, rate limit or an error on the provider's side. A later try can succeed. */
    @SerialName("unavailable")
    UNAVAILABLE,

    /** The provider did not accept the request: the key, the balance or the parameters. A later try will not help. */
    @SerialName("rejected_request")
    REJECTED_REQUEST,

    @SerialName("refused")
    REFUSED,

    /** The answer did not fit into the token limit. */
    @SerialName("truncated")
    TRUNCATED,

    @SerialName("broken_answer")
    BROKEN_ANSWER,
}

data class TokenUsage(
    val input: Long,
    val output: Long,
) {
    operator fun plus(other: TokenUsage) = TokenUsage(input + other.input, output + other.output)

    companion object {
        val NONE = TokenUsage(0, 0)
    }
}

/** USD per million tokens. */
data class LlmPrice(
    val input: Double,
    val output: Double,
) {
    fun costOf(usage: TokenUsage): Double = (usage.input * input + usage.output * output) / 1_000_000
}
