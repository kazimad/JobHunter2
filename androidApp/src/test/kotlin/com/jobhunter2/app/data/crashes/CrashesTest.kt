package com.jobhunter2.app.data.crashes

import com.jobhunter2.api.Vacancy
import kotlinx.serialization.json.Json
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class CrashesTest {
    private val secret = "Bike rental company looks for"

    /** Spec 004, AC-46. A real error of the parser, because it does quote the text. */
    @Test
    fun aReportHasNoTexts() {
        val parser = assertFailsWith<IllegalArgumentException> { Json.decodeFromString<Vacancy>("[\"$secret\"") }
        assertContains(parser.stackTraceToString(), secret)
        val error = IllegalStateException("Cannot show $secret", parser).apply { addSuppressed(IOException(secret)) }
        val reported = mutableListOf<Pair<Thread, Throwable>>()

        HandlerWithoutTexts { thread, crash -> reported += thread to crash }.uncaughtException(
            Thread.currentThread(),
            error,
        )

        val (thread, crash) = reported.single()
        assertEquals(Thread.currentThread(), thread)
        assertFalse(secret in crash.stackTraceToString(), crash.stackTraceToString())
        assertEquals("java.lang.IllegalStateException", crash.message)
        assertContentEquals(error.stackTrace, crash.stackTrace)
        assertEquals(parser.javaClass.name, crash.cause?.message)
        assertContentEquals(parser.stackTrace, crash.cause?.stackTrace)
        assertNull(crash.cause?.cause)
    }

    @Test
    fun aCircleOfCausesEnds() {
        val first = IllegalStateException()
        val second = IllegalStateException(first)
        first.initCause(second)
        assertEquals(8, generateSequence<Throwable>(first.withoutTexts()) { it.cause }.count())
    }
}
