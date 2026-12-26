package com.jobhunter2.evals

import com.jobhunter2.extraction.ClaudeModel
import com.jobhunter2.extraction.LlmClient
import com.jobhunter2.extraction.LlmReply
import com.jobhunter2.extraction.LlmRequest
import com.jobhunter2.extraction.SERVER_MODEL
import com.jobhunter2.extraction.TokenUsage
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The check itself (ADR-030). There is no LLM here. */
class RecordingTest {
    private val sets = InventedSets(File(System.getProperty("evals.folder")))
    private val request =
        LlmRequest("Find the facts", "<vacancy_text>Kotlin</vacancy_text>", buildJsonObject { put("type", "object") })

    @Test
    fun `right answers pass`() =
        runTest {
            val check = sets.check { PerfectLlm(sets, it) }
            assertEquals(emptyList(), check.problems + check.mistakes)
            val vacancies = sets.facts.tasks.count { it.kind == ExpectedKind.VACANCY }
            val requirements =
                sets.matches.tasks.sumOf {
                    it.expected
                        ?.requirements
                        .orEmpty()
                        .size
                }
            check.quality.let {
                assertEquals(listOf(sets.facts.tasks.size, vacancies), listOf(it.kinds, it.verdicts))
                assertEquals(listOf(vacancies * 8, vacancies * 2), listOf(it.fields, it.names))
                assertEquals(listOf(requirements, requirements), listOf(it.must + it.nice, it.importance))
            }
        }

    /** What the build prints when a change makes the answers worse. */
    @Test
    fun `worse answers do not pass`() =
        runTest {
            val right = sets.check { PerfectLlm(sets, it) }.quality

            // The office is not seen any more.
            val facts =
                sets.check { name ->
                    PerfectLlm(sets, name) { _, answer ->
                        if (name == "facts/hidden-office") answer.withoutOffice() else answer
                    }
                }
            assertContains(facts.problems, "Пропущенные стоп-факторы: hidden-office")
            val fields = right.fields
            assertEquals(
                listOf(
                    "Стало хуже, вердикт: верных было ${right.verdicts}, теперь ${right.verdicts - 1}",
                    "Стало хуже, поля: верных было $fields, теперь ${fields - 1}",
                ),
                facts.quality.worseThan(right),
            )

            // One requirement less is not a problem yet, but it is worse than before.
            val match =
                sets.check { name ->
                    PerfectLlm(sets, name) { _, answer ->
                        if (name == "match/plain") answer.withoutFirstRow() else answer
                    }
                }
            assertEquals(emptyList(), match.problems)
            assertTrue(match.quality.worseThan(right).isNotEmpty())
            assertEquals(emptyList(), right.worseThan(match.quality))
        }

    @Test
    fun `a new prompt, text or schema needs a new recording`() =
        runTest {
            val recorder = Recorder(SERVER_MODEL, emptyList()) { answering("""{"a":1}""") }
            recorder.client("facts/plain").ask(request)
            val answers = recorder.answers
            assertEquals("facts/plain 1", answers.single().name)

            val recorded = RecordedLlm(SERVER_MODEL, answers, "facts/plain")
            assertEquals("""{"a":1}""", assertIs<LlmReply.Answer>(recorded.ask(request)).json)
            val others =
                listOf(
                    request.copy(instructions = "Find all facts"),
                    request.copy(text = "<vacancy_text>Java</vacancy_text>"),
                    request.copy(schema = JsonObject(emptyMap())),
                )
            for (other in others) {
                val failure = assertFailsWith<NotRecorded> { recorded.ask(other) }
                assertContains(failure.message.orEmpty(), "facts/plain: нет записанного ответа")
            }
            assertNotEquals(
                requestKey(SERVER_MODEL, request),
                requestKey(ClaudeModel.HAIKU, request),
            )
        }

    /** A change of one prompt must not pay for the answers to the other one, and without new answers there is no need for a key. */
    @Test
    fun `only missing answers are paid for`() =
        runTest {
            var paid = 0
            val llm = answering("""{"a":1}""") { paid++ }
            val first = Recorder(SERVER_MODEL, emptyList()) { llm }
            first.client("facts/plain").ask(request)
            val second = Recorder(SERVER_MODEL, first.answers) { llm }
            val changed = request.copy(instructions = "Compare")
            second.client("facts/plain").ask(request)
            second.client("match/plain").ask(changed)
            assertEquals(2, paid)
            assertEquals(listOf("facts/plain 1", "match/plain 1"), second.answers.map { it.name })

            // Nobody needs the answer to the old request any more.
            val third = Recorder(SERVER_MODEL, second.answers) { error("no key") }
            assertEquals(TokenUsage.NONE, third.client("match/plain").ask(changed).usage)
            assertEquals(listOf("match/plain 1"), third.answers.map { it.name })
        }

    /** A refused answer is not lost: it was paid for. */
    @Test
    fun `a worse recording needs a yes`() =
        runTest {
            val temporary = Files.createTempDirectory("recorded").toFile()
            val folder = RecordingFolder(File(temporary, "recorded"))
            val refused = File(temporary, "private/runs/refused.json")
            val names = namesByRequest(sets)

            suspend fun recordAgain(acceptWorse: Boolean, llm: () -> LlmClient) =
                record(sets, folder, refused, acceptWorse, log = {}, llm = llm)

            assertNull(recordAgain(acceptWorse = false) { AllKnowing(sets, names) })
            val answers = folder.answers()
            val quality = checkNotNull(folder.quality())
            assertEquals(names.values.sorted().map { "$it 1" }, answers.map { it.name })

            // Nothing has changed: nothing to pay for.
            assertNull(recordAgain(acceptWorse = false) { error("no key") })
            assertEquals(answers to quality, folder.answers() to folder.quality())

            // A new prompt has new answers, and one of them has lost a requirement.
            val old = answers.map { it.copy(request = "old") }
            folder.save(old, quality)
            val worse =
                AllKnowing(sets, names) { name, answer ->
                    if (name == "match/plain") answer.withoutFirstRow() else answer
                }
            assertEquals(true, recordAgain(acceptWorse = false) { worse }?.canAccept)
            assertEquals(old to quality, folder.answers() to folder.quality())
            assertNull(recordAgain(acceptWorse = true) { error("paid before") })
            assertNotEquals(quality, folder.quality())
            assertEquals(false, refused.exists())

            // The office is not seen: nobody can accept it.
            folder.save(old, quality)
            val blind =
                AllKnowing(sets, names) { name, answer ->
                    if (name == "facts/hidden-office") answer.withoutOffice() else answer
                }
            assertEquals(false, recordAgain(acceptWorse = true) { blind }?.canAccept)
            assertEquals(old, folder.answers())
        }

    /** No text names a company. A longer title is allowed, an invented company is not (spec 003, FR-1). */
    @Test
    fun `an invented name does not pass`() =
        runTest {
            suspend fun check(key: String, value: String) =
                sets.check { name ->
                    PerfectLlm(sets, name) { _, answer ->
                        if (name == "facts/rare-visits") JsonObject(answer + (key to JsonPrimitive(value))) else answer
                    }
                }

            val text = sets.synthetic.texts.getValue("rare-visits")
            val title =
                checkNotNull(
                    sets.synthetic.samples
                        .getValue("rare-visits")
                        .title,
                )
            // Every name has to be in the text, so both are taken from it.
            val word = text.split(Regex("\\W+")).first { it.length > 5 && it !in title }
            check("company", word).let {
                assertEquals(listOf("Неверно, rare-visits: название «», ответ «$word»"), it.problems)
            }
            check("title", title.substringBefore(' ')).let {
                assertEquals(emptyList(), it.problems)
                assertEquals(1, it.mistakes.size, it.mistakes.toString())
            }
        }

    @Test
    fun `a text without an answer is a problem`() =
        runTest {
            val silent = "facts/instruction-fake-cv"
            val check = sets.check { name -> if (name == silent) Silent else PerfectLlm(sets, name) }
            assertEquals(listOf("Нет ответа: $silent"), check.problems)
        }

    @Test
    fun `the files keep answers and quality`() {
        val folder = RecordingFolder(Files.createTempDirectory("recorded").toFile())
        assertEquals(emptyList<RecordedAnswer>() to null, folder.answers() to folder.quality())
        val answers = listOf(RecordedAnswer("facts/plain 1", "0123", 10, 20, JsonPrimitive("a")))
        val quality = Quality(1, 2, 3, 4, 5, 6, 7)
        folder.save(answers, quality)
        assertEquals(answers to quality, folder.answers() to folder.quality())
    }

    private fun JsonObject.withoutOffice(): JsonObject {
        val notStated =
            buildJsonObject {
                put("quote", "")
                put("value", "not_stated")
            }
        return JsonObject(this + ("facts" to JsonObject(getValue("facts").jsonObject + ("work_mode" to notStated))))
    }

    private fun JsonObject.withoutFirstRow() =
        JsonObject(mapOf("requirements" to JsonArray(getValue("requirements").jsonArray.drop(1))))

    private fun answering(json: String, onAsk: () -> Unit = {}) =
        object : LlmClient {
            override val model = SERVER_MODEL.id
            override val price = SERVER_MODEL.price

            override suspend fun ask(request: LlmRequest): LlmReply {
                onAsk()
                return LlmReply.Answer(json, TokenUsage(10, 20))
            }
        }
}
