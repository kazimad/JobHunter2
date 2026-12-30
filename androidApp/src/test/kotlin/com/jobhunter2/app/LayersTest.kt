package com.jobhunter2.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** The same rules as in the test of :client with this name (ADR-044). Only the app itself puts the layers together. */
class LayersTest {
    @Test
    fun `data does not know the screens`() =
        assertEquals(emptyList(), foreign("data", "$PACKAGE.presentation.", "$PACKAGE.di.", "androidx.compose."))

    @Test
    fun `the screens do not know where the data are`() =
        assertEquals(
            emptyList(),
            foreign("presentation", "$PACKAGE.data.", "$PACKAGE.di.", "androidx.room3.", "io.ktor."),
        )

    @Test
    fun `every other file has a layer`() =
        assertEquals(
            setOf("JobHunterApp.kt", "MainActivity.kt", "data", "di", "presentation"),
            files(ROOT).map { it.relativeTo(File(ROOT)).path.substringBefore(File.separator) }.toSet(),
        )

    /** The lines of [layer] that have one of [names]. A full name in the code counts too. */
    private fun foreign(layer: String, vararg names: String) =
        files("$ROOT/$layer").flatMap { file ->
            file.readLines().filter { line -> names.any { it in line } }.map { "${file.name}: $it" }
        }

    private fun files(folder: String) =
        File(folder)
            .walk()
            .filter { it.extension == "kt" }
            .toList()
            .also { check(it.isNotEmpty()) }

    private companion object {
        const val PACKAGE = "com.jobhunter2.app"
        const val ROOT = "src/main/kotlin/com/jobhunter2/app"
    }
}
