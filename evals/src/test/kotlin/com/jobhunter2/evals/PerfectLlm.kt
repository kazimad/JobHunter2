package com.jobhunter2.evals

import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.MatchAnswer
import com.jobhunter2.extraction.FailureReason
import com.jobhunter2.extraction.LlmClient
import com.jobhunter2.extraction.LlmReply
import com.jobhunter2.extraction.LlmRequest
import com.jobhunter2.extraction.SERVER_MODEL
import com.jobhunter2.extraction.TokenUsage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.util.concurrent.ConcurrentHashMap

/** Knows the right answer to every invented text. [change] can spoil it. Costs nothing. */
class PerfectLlm(
    private val sets: InventedSets,
    private val name: String,
    private val change: (name: String, answer: JsonObject) -> JsonObject = { _, answer -> answer },
) : LlmClient {
    override val model = SERVER_MODEL.id
    override val price = SERVER_MODEL.price

    override suspend fun ask(request: LlmRequest): LlmReply {
        val id = name.substringAfter('/')
        val answer = if (name.startsWith("facts/")) facts(id) else requirements(id)
        return LlmReply.Answer(change(name, answer).toString(), TokenUsage(3_000, 800))
    }

    private fun facts(id: String): JsonObject {
        val task = sets.facts.tasks.find { it.id == id }
        return buildJsonObject {
            put("kind", kinds.getValue(task?.kind ?: ExpectedKind.VACANCY))
            put("title", task?.name?.title.orEmpty())
            put("company", "")
            put("facts", withDefaults.encodeToJsonElement(task?.facts ?: Facts()))
        }
    }

    private fun requirements(id: String): JsonObject {
        val sample =
            checkNotNull(
                sets.matches.tasks
                    .first { it.id == id }
                    .expected,
            )
        return buildJsonObject {
            putJsonArray("requirements") {
                for (row in sample.requirements) {
                    add(
                        buildJsonObject {
                            put("vacancy_quote", row.quote)
                            put("importance", withDefaults.encodeToJsonElement(row.importance))
                            put("cv_quote", if (row.answer == MatchAnswer.MISSING) "" else row.cvQuote.orEmpty())
                            put("answer", withDefaults.encodeToJsonElement(row.answer))
                        },
                    )
                }
            }
        }
    }

    private companion object {
        val withDefaults = Json { encodeDefaults = true }
        val kinds =
            mapOf(
                ExpectedKind.VACANCY to "vacancy",
                ExpectedKind.OTHER_LANGUAGE to "other_language",
                ExpectedKind.NOT_A_VACANCY to "not_a_vacancy",
            )
    }
}

/** What every request is about. A request does not say it. */
suspend fun namesByRequest(sets: InventedSets): Map<String, String> {
    val names = ConcurrentHashMap<String, String>()
    sets.check { name ->
        val perfect = PerfectLlm(sets, name)
        object : LlmClient by perfect {
            override suspend fun ask(request: LlmRequest): LlmReply {
                names[request.text] = name
                return perfect.ask(request)
            }
        }
    }
    return names
}

/** One [PerfectLlm] for all texts. */
class AllKnowing(
    private val sets: InventedSets,
    private val names: Map<String, String>,
    private val change: (name: String, answer: JsonObject) -> JsonObject = { _, answer -> answer },
) : LlmClient {
    override val model = SERVER_MODEL.id
    override val price = SERVER_MODEL.price

    override suspend fun ask(request: LlmRequest): LlmReply =
        PerfectLlm(sets, names.getValue(request.text), change).ask(request)
}

/** No network. */
object Silent : LlmClient {
    override val model = SERVER_MODEL.id
    override val price = SERVER_MODEL.price

    override suspend fun ask(request: LlmRequest): LlmReply = LlmReply.Failure(FailureReason.UNAVAILABLE)
}
