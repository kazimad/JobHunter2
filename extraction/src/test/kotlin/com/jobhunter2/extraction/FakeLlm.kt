package com.jobhunter2.extraction

import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.wireName
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Gives the prepared replies one by one and remembers the requests. */
internal class FakeLlm(
    private vararg val replies: LlmReply,
    private val delays: List<Duration> = emptyList(),
) : LlmClient {
    val requests = mutableListOf<LlmRequest>()
    override val model = "fake-1"
    override val price = LlmPrice(input = 2.0, output = 10.0)

    override suspend fun ask(request: LlmRequest): LlmReply {
        val number = requests.size
        requests += request
        delay(delays.getOrElse(number) { 1.seconds })
        return replies[number]
    }
}

internal val USAGE = TokenUsage(input = 1_000, output = 100)

internal fun answer(json: Any) = LlmReply.Answer(json.toString(), USAGE)

/** A valid answer where nothing is stated, except [facts], [title] and [company]. */
internal fun answerJson(
    kind: String = "vacancy",
    vararg facts: Pair<Field, JsonObject>,
    title: String = "",
    company: String = "",
): JsonObject =
    buildJsonObject {
        put("kind", kind)
        put("title", title)
        put("company", company)
        putJsonObject("facts") {
            Field.entries.forEach { field -> put(field.wireName, facts.toMap()[field] ?: notStated(field)) }
        }
    }

internal fun fact(value: String, quote: String): JsonObject =
    buildJsonObject {
        put("quote", quote)
        put("value", value)
    }

internal fun contract(vararg values: String, quote: String): JsonObject =
    buildJsonObject {
        put("quote", quote)
        putJsonArray("value") { values.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
    }

private fun notStated(field: Field): JsonObject =
    if (field == Field.CONTRACT) contract("not_stated", quote = "") else fact("not_stated", "")

/** Invented, like every text in these tests. */
internal val VACANCY =
    """
    Senior Android Developer
    Location: Kraków

    We build an app for bike rental. You will own the Android client and work with a team of five.
    We meet in the office 2 days a week. We offer a B2B contract, 150-180 PLN per hour.
    Good English is required.
    """.trimIndent()
