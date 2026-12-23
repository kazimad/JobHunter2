package com.jobhunter2.extraction

import com.anthropic.client.okhttp.AnthropicOkHttpClientAsync
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

/** The real SDK against a local server: no key, no network and no cost. */
class ClaudeClientTest {
    private var status = 200
    private var body = ""
    private lateinit var sent: JsonObject

    private val server =
        HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            createContext("/v1/messages") { exchange ->
                sent = Json.parseToJsonElement(exchange.requestBody.reader().readText()).jsonObject
                exchange.responseHeaders.add("content-type", "application/json")
                exchange.sendResponseHeaders(status, body.toByteArray().size.toLong())
                exchange.responseBody.use { it.write(body.toByteArray()) }
            }
            start()
        }

    private val client =
        ClaudeClient(
            ClaudeModel.HAIKU,
            AnthropicOkHttpClientAsync
                .builder()
                .apiKey("test")
                .baseUrl("http://127.0.0.1:${server.address.port}")
                .maxRetries(0)
                .build(),
        )

    @AfterTest
    fun stop() {
        client.close()
        server.stop(0)
    }

    @Test
    fun `the request keeps the vacancy apart from the instructions`() {
        body = message("end_turn", "{}")

        ask()

        assertEquals("claude-haiku-5-5", sent.getValue("model").jsonPrimitive.content)
        assertFalse("bike rental" in sent.getValue("system").toString())
        assertContains(sent.getValue("messages").toString(), "bike rental")
        assertFalse("temperature" in sent)
    }

    @Test
    fun `the schema reaches the API unchanged and in the same order`() {
        body = message("end_turn", "{}")

        ask()

        val config = sent.getValue("output_config").jsonObject
        assertEquals(JsonPrimitive("medium"), config["effort"])
        val format = config.getValue("format").jsonObject
        assertEquals(JsonPrimitive("json_schema"), format["type"])
        assertEquals(ANSWER_SCHEMA, format["schema"])
        // Equal JSON objects can have a different order, and here the order matters.
        assertEquals(
            ANSWER_SCHEMA.getValue("properties").toString(),
            format
                .getValue("schema")
                .jsonObject
                .getValue("properties")
                .toString(),
        )
    }

    @Test
    fun `the answer is the last text block`() {
        body = message("end_turn", """{"kind":"vacancy"}""")

        assertEquals(LlmReply.Answer("""{"kind":"vacancy"}""", TokenUsage(input = 1_200, output = 340)), ask())
    }

    @Test
    fun `stop reasons become failures and keep the usage`() {
        val expected =
            mapOf(
                "refusal" to FailureReason.REFUSED,
                "max_tokens" to FailureReason.TRUNCATED,
                "schema_enforcement_failed" to FailureReason.BROKEN_ANSWER,
            )

        expected.forEach { (stopReason, reason) ->
            body = message(stopReason, "{")
            assertEquals(LlmReply.Failure(reason, TokenUsage(input = 1_200, output = 340)), ask())
        }
    }

    @Test
    fun `HTTP errors become failures`() {
        val expected =
            mapOf(
                400 to FailureReason.REJECTED_REQUEST,
                401 to FailureReason.REJECTED_REQUEST,
                429 to FailureReason.UNAVAILABLE,
                500 to FailureReason.UNAVAILABLE,
                529 to FailureReason.UNAVAILABLE,
            )

        body = """{"type":"error","error":{"type":"api_error","message":"no"}}"""
        expected.forEach { (code, reason) ->
            status = code
            assertEquals(reason, assertIs<LlmReply.Failure>(ask()).reason, "HTTP $code")
        }
    }

    @Test
    fun `no connection is a failure`() {
        server.stop(0)

        assertEquals(LlmReply.Failure(FailureReason.UNAVAILABLE), ask())
    }

    private fun ask(): LlmReply = runBlocking { client.ask(factsRequest(VACANCY)) }

    private fun message(stopReason: String, text: String) =
        """
        {
          "id": "msg_1", "type": "message", "role": "assistant", "model": "claude-haiku-5-5",
          "content": [
            {"type": "thinking", "thinking": "", "signature": "s"},
            {"type": "text", "text": ${JsonPrimitive(text)}}
          ],
          "stop_reason": "$stopReason", "stop_sequence": null,
          "usage": {"input_tokens": 1200, "output_tokens": 340}
        }
        """.trimIndent()
}
