package com.jobhunter2.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a layer may see (ADR-044). The layers are packages and not modules, so the compiler does not check it. */
class LayersTest {
    @Test
    fun `domain knows no other layer and no library of theirs`() =
        assertEquals(
            emptyList(),
            foreign("domain", "data", "presentation", "di", libraries = OF_DATA + OF_PRESENTATION),
        )

    @Test
    fun `data does not know the screens`() =
        assertEquals(emptyList(), foreign("data", "presentation", "di", libraries = OF_PRESENTATION))

    @Test
    fun `the screens do not know where the data are`() =
        assertEquals(emptyList(), foreign("presentation", "data", "di", libraries = OF_DATA))

    @Test
    fun `every file has a layer`() =
        assertEquals(
            setOf("data", "di", "domain", "presentation"),
            files(ROOT).map { it.relativeTo(File(ROOT)).path.substringBefore(File.separator) }.toSet(),
        )

    /** The lines of [layer] that name another [layers] or one of [libraries]. A full name in the code counts too. */
    private fun foreign(layer: String, vararg layers: String, libraries: List<String>): List<String> {
        val names = layers.map { "$PACKAGE.$it." } + libraries
        return files("$ROOT/$layer").flatMap { file ->
            file.readLines().filter { line -> names.any { it in line } }.map { "${file.name}: $it" }
        }
    }

    private fun files(folder: String) =
        File(folder)
            .walk()
            .filter { it.extension == "kt" }
            .toList()
            .also { check(it.isNotEmpty()) }

    private companion object {
        const val PACKAGE = "com.jobhunter2.app"
        const val ROOT = "src/commonMain/kotlin/com/jobhunter2/app"
        val OF_DATA = listOf("androidx.room3.", "androidx.sqlite.", "io.ktor.")
        val OF_PRESENTATION = listOf("androidx.lifecycle.", "androidx.compose.")
    }
}
