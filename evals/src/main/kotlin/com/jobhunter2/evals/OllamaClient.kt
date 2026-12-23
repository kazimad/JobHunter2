package com.jobhunter2.evals

import com.jobhunter2.extraction.FailureReason
import com.jobhunter2.extraction.LlmClient
import com.jobhunter2.extraction.LlmPrice
import com.jobhunter2.extraction.LlmReply
import com.jobhunter2.extraction.LlmRequest
import com.jobhunter2.extraction.TokenUsage
import kotlinx.coroutines.future.await
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** A free local model. Only a control for the measurement, not a candidate for the server (ADR-005). */
class OllamaClient(
    override val model: String,
    private val baseUrl: String = "http://localhost:11434",
) : LlmClient {
    override val price = LlmPrice(input = 0.0, output = 0.0)
    private val http = HttpClient.newHttpClient()

    override suspend fun ask(request: LlmRequest): LlmReply {
        val post =
            HttpRequest
                .newBuilder(URI("$baseUrl/api/chat"))
                .header("content-type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(request.toBody().toString()))
                .build()
        val response =
            try {
                http.sendAsync(post, HttpResponse.BodyHandlers.ofString()).await()
            } catch (_: IOException) {
                return LlmReply.Failure(FailureReason.UNAVAILABLE)
            }
        return when (response.statusCode()) {
            200 -> json.decodeFromString<ChatResponse>(response.body()).toReply()
            in 400..499 -> LlmReply.Failure(FailureReason.REJECTED_REQUEST)
            else -> LlmReply.Failure(FailureReason.UNAVAILABLE)
        }
    }

    private fun LlmRequest.toBody(): JsonObject =
        buildJsonObject {
            put("model", model)
            put("stream", false)
            put("format", schema)
            putJsonObject("options") {
                put("num_ctx", CONTEXT_TOKENS)
                put("num_predict", MAX_OUTPUT_TOKENS)
            }
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "system")
                    // The Ollama docs advise to repeat the schema in the prompt.
                    put("content", "$instructions\n\nAnswer only with JSON that follows this schema:\n$schema")
                }
                addJsonObject {
                    put("role", "user")
                    put("content", text)
                }
            }
        }

    private companion object {
        const val CONTEXT_TOKENS = 32_768
        const val MAX_OUTPUT_TOKENS = 8_000
    }
}

@Serializable
private data class ChatResponse(
    val message: Message,
    @SerialName("done_reason") val doneReason: String? = null,
    @SerialName("prompt_eval_count") val promptTokens: Long = 0,
    @SerialName("eval_count") val outputTokens: Long = 0,
) {
    @Serializable
    data class Message(
        val content: String = "",
    )

    fun toReply(): LlmReply {
        val usage = TokenUsage(promptTokens, outputTokens)
        return if (doneReason == "length") {
            LlmReply.Failure(FailureReason.TRUNCATED, usage)
        } else {
            LlmReply.Answer(message.content, usage)
        }
    }
}
