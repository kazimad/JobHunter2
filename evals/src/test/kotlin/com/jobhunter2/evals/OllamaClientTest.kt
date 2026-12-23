package com.jobhunter2.evals

import com.jobhunter2.extraction.FailureReason
import com.jobhunter2.extraction.LlmReply
import com.jobhunter2.extraction.LlmRequest
import com.jobhunter2.extraction.TokenUsage
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class OllamaClientTest {
    private var status = 200
    private var body = ""
    private lateinit var sent: JsonObject

    private val server =
        HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            createContext("/api/chat") { exchange ->
                sent = Json.parseToJsonElement(exchange.requestBody.reader().readText()).jsonObject
                exchange.sendResponseHeaders(status, body.toByteArray().size.toLong())
                exchange.responseBody.use { it.write(body.toByteArray()) }
            }
            start()
        }

    private val client = OllamaClient("gpt-oss:20b", "http://127.0.0.1:${server.address.port}")
    private val schema = buildJsonObject { put("type", "object") }

    @AfterTest
    fun stop() = server.stop(0)

    @Test
    fun `the request has the schema and keeps the text apart from the instructions`() {
        body = """{"message": {"content": "{}"}, "done_reason": "stop"}"""

        ask()

        assertEquals(schema, sent["format"])
        assertEquals(JsonPrimitive(false), sent["stream"])
        val (system, user) = sent.getValue("messages").jsonArray.map { it.jsonObject.getValue("content").jsonPrimitive }
        assertContains(system.content, "our rules")
        assertFalse("vacancy" in system.content)
        assertEquals("the vacancy", user.content)
    }

    @Test
    fun `the answer comes with the token counts`() {
        body =
            """
            {"message": {"role": "assistant", "thinking": "hm", "content": "{}"}, "done_reason": "stop",
             "prompt_eval_count": 900, "eval_count": 70, "total_duration": 5}
            """.trimIndent()

        assertEquals(LlmReply.Answer("{}", TokenUsage(input = 900, output = 70)), ask())
    }

    @Test
    fun `problems become failures`() {
        body = """{"message": {"content": "{"}, "done_reason": "length", "prompt_eval_count": 1, "eval_count": 2}"""
        assertEquals(LlmReply.Failure(FailureReason.TRUNCATED, TokenUsage(1, 2)), ask())

        body = """{"error": "model not found"}"""
        status = 404
        assertEquals(LlmReply.Failure(FailureReason.REJECTED_REQUEST), ask())
        status = 500
        assertEquals(LlmReply.Failure(FailureReason.UNAVAILABLE), ask())

        server.stop(0)
        assertEquals(LlmReply.Failure(FailureReason.UNAVAILABLE), ask())
    }

    private fun ask(): LlmReply = runBlocking { client.ask(LlmRequest("our rules", "the vacancy", schema)) }
}
