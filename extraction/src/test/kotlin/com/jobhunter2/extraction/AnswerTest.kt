package com.jobhunter2.extraction

import com.jobhunter2.analysis.Currency
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.Period
import com.jobhunter2.analysis.RateFact
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.analysis.WorkloadFact
import com.jobhunter2.analysis.wireName
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnswerTest {
    private val factSchemas = ANSWER_SCHEMA.property("facts").getValue("properties").jsonObject

    @Test
    fun `the schema has every fact in the order of the rules`() {
        assertEquals(Field.entries.map { it.wireName }, factSchemas.keys.toList())
    }

    @Test
    fun `the quote goes before the value`() {
        factSchemas.values.forEach { schema ->
            assertEquals(
                listOf("quote", "value"),
                schema.jsonObject
                    .getValue("properties")
                    .jsonObject.keys
                    .take(2),
            )
        }
    }

    @Test
    fun `the schema has the same extra values as the facts`() {
        assertEquals(names(WorkloadFact.serializer().descriptor), propertyNames(Field.WORKLOAD))
        assertEquals(names(RateFact.serializer().descriptor), propertyNames(Field.RATE))
    }

    @Test
    fun `every object is closed and every property is required`() {
        val objects = ANSWER_SCHEMA.all().filter { it["type"] == JsonPrimitive("object") }

        assertEquals(2 + Field.entries.size, objects.size)
        objects.forEach { schema ->
            assertEquals(JsonPrimitive(false), schema["additionalProperties"])
            assertEquals(
                schema
                    .getValue("properties")
                    .jsonObject.keys
                    .toList(),
                schema.getValue("required").jsonArray.map { it.jsonPrimitive.content },
            )
        }
    }

    @Test
    fun `the schema has every part of the answer`() {
        val parts = names(LlmAnswer.serializer().descriptor)
        assertEquals(setOf("kind", "title", "company", "facts"), parts)
        assertEquals(parts, ANSWER_SCHEMA.getValue("properties").jsonObject.keys)
    }

    /** Haiku 5.5 accepts at most 16 parameters with several types. */
    @Test
    fun `the schema stays inside the limit on nullable values`() {
        assertTrue(ANSWER_SCHEMA.all().count { "anyOf" in it || it["type"] is JsonArray } <= 16)
    }

    @Test
    fun `an answer in another case is accepted`() {
        val rate =
            JsonObject(
                fact("Stated", "150-180 PLN") +
                    mapOf(
                        "min" to JsonPrimitive(150),
                        "max" to JsonNull,
                        "currency" to JsonPrimitive("pln"),
                        "period" to JsonPrimitive("Hour"),
                    ),
            )
        val json = answerJson("Vacancy", Field.WORK_MODE to fact("Remote", "Remote"), Field.RATE to rate)

        val answer = assertNotNull(parseAnswer(json.toString()))

        assertEquals(TextKind.VACANCY, answer.kind)
        assertEquals(WorkMode.REMOTE, answer.facts.workMode.value)
        assertEquals(150.0, answer.facts.rate.min)
        assertNull(answer.facts.rate.max)
        assertEquals(Currency.PLN, answer.facts.rate.currency)
        assertEquals(Period.HOUR, answer.facts.rate.period)
    }

    @Test
    fun `a broken answer gives null`() {
        val valid = answerJson()
        val withoutPolish = valid.getValue("facts").jsonObject - "polish"

        assertNotNull(parseAnswer(valid.toString()))
        assertNull(parseAnswer(""))
        assertNull(parseAnswer("[]"))
        assertNull(parseAnswer(valid.toString().dropLast(1)))
        assertNull(parseAnswer(JsonObject(valid + ("facts" to JsonObject(withoutPolish))).toString()))
        assertNull(parseAnswer(JsonObject(valid - "title").toString()))
        assertNull(parseAnswer(JsonObject(valid - "company").toString()))
        assertNull(parseAnswer(answerJson("poem").toString()))
        assertNull(parseAnswer(answerJson(facts = arrayOf(Field.REGION to fact("mars", "Mars"))).toString()))
        assertNull(
            parseAnswer(
                answerJson(facts = arrayOf(Field.CONTRACT to contract("b2b", "not_stated", quote = "B2B"))).toString(),
            ),
        )
    }

    private fun JsonObject.property(name: String): JsonObject =
        getValue("properties").jsonObject.getValue(name).jsonObject

    private fun propertyNames(field: Field): Set<String> =
        factSchemas
            .getValue(field.wireName)
            .jsonObject
            .getValue("properties")
            .jsonObject.keys

    /** `unverified` is set by our code, so the LLM must not see it. */
    private fun names(descriptor: kotlinx.serialization.descriptors.SerialDescriptor): Set<String> =
        (0 until descriptor.elementsCount).map(descriptor::getElementName).toSet() - "unverified"

    private fun JsonElement.all(): List<JsonObject> =
        when (this) {
            is JsonObject -> listOf(this) + values.flatMap { it.all() }
            is JsonArray -> flatMap { it.all() }
            else -> emptyList()
        }
}
