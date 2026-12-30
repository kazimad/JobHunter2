package com.jobhunter2.app

import com.jobhunter2.app.presentation.analysis.Word
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** The String Catalog of the iPhone, which Gradle makes out of the texts of Android (ADR-039). A computer checks it without a Mac. */
class IosStringsTest {
    private val strings =
        Json
            .parseToJsonElement(File("build/generated/strings/Localizable.xcstrings").readText())
            .jsonObject
            .getValue("strings")
            .jsonObject
            .mapValues {
                it.value.jsonObject
                    .getValue("localizations")
                    .jsonObject
            }

    /** iOS would show the name of the text instead of it. */
    @Test
    fun `every text is in both languages`() = assertNone { it.keys != setOf("en", "ru") }

    /** "2 вакансии" and "5 вакансий". */
    @Test
    fun `a number has all its forms`() =
        assertNone { text ->
            val forms = text.mapValues { it.value.forms() }
            forms.values.any { it.isNotEmpty() } &&
                forms != mapOf("en" to setOf("one", "other"), "ru" to setOf("one", "few", "many", "other"))
        }

    /** A place without its argument can stop the app. */
    @Test
    fun `both languages have the same places for arguments`() =
        assertNone { text ->
            text.values
                .flatMap { it.values() }
                .distinctBy { places(it) }
                .size > 1
        }

    /** The iPhone sends no reports of crashes (ADR-041), so its privacy policy must not speak about them. */
    @Test
    fun `no text is empty or about another phone`() =
        assertNone { text ->
            text.values.flatMap { it.values() }.any { it.isBlank() || "Android" in it || "Firebase" in it }
        }

    /** The words of a fact are looked up by name there. On Android the compiler finds them. */
    @Test
    fun `the words of the facts have texts`() = assertEquals(emptyList(), Word.entries.map { it.key } - strings.keys)

    private fun assertNone(isWrong: (JsonObject) -> Boolean) =
        assertEquals(emptySet(), strings.filterValues(isWrong).keys)

    private fun JsonObject.plural() = get("variations")?.jsonObject?.getValue("plural")?.jsonObject

    private fun Any.forms() = (this as JsonObject).plural()?.keys.orEmpty()

    private fun Any.values() =
        (this as JsonObject).let { it.plural()?.values ?: listOf(it) }.map {
            it.jsonObject
                .getValue("stringUnit")
                .jsonObject
                .getValue("value")
                .jsonPrimitive
                .content
        }

    private fun places(text: String) = Regex("%(\\d\\$)?(lld|@)").findAll(text).map { it.value }.toSet()
}
