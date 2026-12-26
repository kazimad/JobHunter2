package com.jobhunter2.evals

import com.jobhunter2.extraction.ClaudeClient
import com.jobhunter2.extraction.ClaudeModel
import com.jobhunter2.extraction.LlmClient
import com.jobhunter2.extraction.LlmPrice
import com.jobhunter2.extraction.LlmReply
import com.jobhunter2.extraction.LlmRequest
import com.jobhunter2.extraction.TokenUsage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * A real answer of the model about an invented text (ADR-030). The answers lie in git, so CI checks the quality without a key and
 * without money. Never record a real vacancy or a real CV: an answer holds their words.
 */
@Serializable
data class RecordedAnswer(
    /** The text and the number of the call. It is for the reader of the file. */
    val name: String,
    /** See [requestKey]. */
    val request: String,
    @SerialName("input_tokens") val inputTokens: Long,
    @SerialName("output_tokens") val outputTokens: Long,
    val answer: JsonElement,
)

/** Another model, setting, prompt, schema or text gives another key: the old answer says nothing about it. */
internal fun requestKey(model: ClaudeModel, request: LlmRequest): String =
    MessageDigest
        .getInstance("SHA-256")
        .digest(
            listOf(model.id, ClaudeClient.SETTINGS, request.instructions, request.schema.toString(), request.text)
                .joinToString("\u0000")
                .toByteArray(),
        ).joinToString("") { "%02x".format(it) }
        .take(16)

/** Answers only what was recorded, for [name]. Costs nothing. */
class RecordedLlm(
    private val claude: ClaudeModel,
    answers: List<RecordedAnswer>,
    private val name: String,
) : LlmClient {
    private val answers = answers.associateBy { it.request }
    override val model: String get() = claude.id
    override val price: LlmPrice get() = claude.price

    override suspend fun ask(request: LlmRequest): LlmReply =
        answers[requestKey(claude, request)]?.toReply() ?: throw NotRecorded(name)
}

/** Not a failure of the model: the check itself is out of date. */
class NotRecorded(
    name: String,
) : IllegalStateException(
        "$name: нет записанного ответа. Изменились модель, её настройки, промпт, схема, текст или проверка цитат. " +
            "Запиши ответы заново, это стоит денег: ./gradlew :evals:record",
    )

/** Asks [llm] only what is not in [old], and keeps every answer that was needed. */
class Recorder(
    private val claude: ClaudeModel,
    old: List<RecordedAnswer>,
    llm: () -> LlmClient,
) {
    private val old = old.associateBy { it.request }
    private val used = ConcurrentHashMap<String, RecordedAnswer>()

    /** Not needed when everything is recorded. Then there is no need for a key either. */
    private val llm by lazy(llm)

    /** In the order of names: a new recording must be easy to compare with the old one. */
    val answers: List<RecordedAnswer> get() = used.values.sortedBy { it.name }

    /** For one text: [name] is its id. */
    fun client(name: String): LlmClient =
        object : LlmClient {
            private var calls = 0
            override val model: String get() = claude.id
            override val price: LlmPrice get() = claude.price

            override suspend fun ask(request: LlmRequest): LlmReply {
                calls++
                val key = requestKey(claude, request)
                old[key]?.let {
                    used[key] = it.copy(name = "$name $calls")
                    // It was paid for before.
                    return LlmReply.Answer(it.answer.toString(), TokenUsage.NONE)
                }
                val reply = llm.ask(request)
                if (reply is LlmReply.Answer) {
                    val answer = json.parseToJsonElement(reply.json)
                    used[key] = RecordedAnswer("$name $calls", key, reply.usage.input, reply.usage.output, answer)
                }
                return reply
            }
        }
}

private fun RecordedAnswer.toReply() = LlmReply.Answer(answer.toString(), TokenUsage(inputTokens, outputTokens))

/** The files of `evals/recorded/`. */
class RecordingFolder(
    private val folder: File,
) {
    /** Empty before the first recording. */
    fun answers(): List<RecordedAnswer> = readAnswers(File(folder, ANSWERS))

    fun quality(): Quality? =
        File(folder, QUALITY).takeIf { it.exists() }?.let { json.decodeFromString<Quality>(it.readText()) }

    fun save(answers: List<RecordedAnswer>, quality: Quality) {
        folder.mkdirs()
        writeAnswers(File(folder, ANSWERS), answers)
        File(folder, QUALITY).writeText(prettyJson.encodeToString(quality) + "\n")
    }

    private companion object {
        const val ANSWERS = "answers.json"
        const val QUALITY = "quality.json"
    }
}

internal fun readAnswers(file: File): List<RecordedAnswer> =
    file.takeIf { it.exists() }?.let { json.decodeFromString<List<RecordedAnswer>>(it.readText()) }.orEmpty()

internal fun writeAnswers(file: File, answers: List<RecordedAnswer>) {
    file.writeText(prettyJson.encodeToString(answers) + "\n")
}
