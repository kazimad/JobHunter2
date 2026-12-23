package com.jobhunter2.evals

import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Currency
import com.jobhunter2.analysis.Exclusivity
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.LanguageLevel
import com.jobhunter2.analysis.Period
import com.jobhunter2.analysis.RateAnswer
import com.jobhunter2.analysis.RateFact
import com.jobhunter2.analysis.Region
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.analysis.Workload
import com.jobhunter2.analysis.WorkloadFact
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** The labelling form reads `fields.json`, the rules use Kotlin classes. This test keeps them equal. */
class FieldsJsonTest {
    private val fields =
        Json
            .parseToJsonElement(File(System.getProperty("evals.fields")).readText())
            .jsonObject
            .getValue("fields")
            .jsonArray
            .map { it.jsonObject }
            .associateBy { it.getValue("id").jsonPrimitive.content }

    @Test
    fun `field names match`() {
        assertEquals(fields.keys.toList(), names(Field.serializer()))
        assertEquals(fields.keys.toList(), names(Facts.serializer()))
    }

    @Test
    fun `options match`() {
        val expected =
            mapOf(
                "work_mode" to names(WorkMode.serializer()),
                "region" to names(Region.serializer()),
                "contract" to names(ContractType.serializer()),
                "polish" to names(LanguageLevel.serializer()),
                "english" to names(LanguageLevel.serializer()),
                "workload" to names(Workload.serializer()),
                "rate" to names(RateAnswer.serializer()),
                "exclusivity" to names(Exclusivity.serializer()),
            )
        assertEquals(
            expected,
            fields.mapValues { (_, field) ->
                field
                    .getValue("options")
                    .jsonObject.keys
                    .toList()
            },
        )
    }

    @Test
    fun `extra values match`() {
        assertEquals(extras("workload").keys.toList(), names(WorkloadFact.serializer()) - COMMON)
        assertEquals(extras("rate").keys.toList(), names(RateFact.serializer()) - COMMON)
        assertEquals(selectOptions("rate", "currency"), names(Currency.serializer()))
        assertEquals(selectOptions("rate", "period"), names(Period.serializer()))
    }

    private fun extras(field: String): Map<String, JsonObject> =
        fields
            .getValue(field)
            .getValue("extras")
            .jsonArray
            .map { it.jsonObject }
            .associateBy { it.getValue("id").jsonPrimitive.content }

    private fun selectOptions(field: String, extra: String): List<String> =
        extras(field)
            .getValue(extra)
            .getValue("options")
            .jsonArray
            .map { it.jsonPrimitive.content }

    private fun names(serializer: KSerializer<*>): List<String> =
        serializer.descriptor.let { d -> (0 until d.elementsCount).map(d::getElementName) }

    private companion object {
        val COMMON = setOf("value", "quote", "unverified")
    }
}
