package com.jobhunter2.evals

import com.jobhunter2.extraction.SERVER_MODEL
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The quality check in CI (ADR-030): real answers of the model go through the code of today. It breaks when the code, the prompt or the
 * model makes the answers worse. `./gradlew :evals:record` makes the files again.
 */
class RecordedQualityTest {
    private val folder = File(System.getProperty("evals.folder"))
    private val recorded = RecordingFolder(File(folder, "recorded"))

    @Test
    fun `the answers of the model are as good as they were`() =
        runTest {
            val answers = recorded.answers()
            val check = InventedSets(folder).check { RecordedLlm(SERVER_MODEL, answers, it) }
            val before = checkNotNull(recorded.quality())
            assertEquals(
                emptyList(),
                check.problems + check.quality.worseThan(before),
                check.mistakes.joinToString("\n"),
            )
            // A better result has to become the new measure. It is free: ./gradlew :evals:record
            assertEquals(before, check.quality)
        }
}
