package com.jobhunter2.evals

import kotlinx.serialization.Serializable

/** The title and the company of one vacancy (spec 003, FR-1). Null when the text does not name it. */
@Serializable
data class VacancyName(
    val title: String? = null,
    val company: String? = null,
)

enum class NameResult {
    RIGHT,

    /** One value is a part of the other, such as `Android Developer` and `Android Developer (Remote)`. A person decides. */
    PART,

    /** Allowed: the app shows the site and the date instead. */
    EMPTY,

    /** The threshold allows none of these. */
    WRONG,
}

fun compareName(expected: String?, actual: String?): NameResult {
    val right = expected.comparable()
    val answer = actual.comparable()
    return when {
        right == answer -> NameResult.RIGHT
        answer.isEmpty() -> NameResult.EMPTY
        right.isEmpty() -> NameResult.WRONG
        right in answer || answer in right -> NameResult.PART
        else -> NameResult.WRONG
    }
}

/** Case, spaces and punctuation do not matter: sites write the same company in different ways. */
private fun String?.comparable(): String = orEmpty().filter { it.isLetterOrDigit() }.lowercase()

/** A title or a company of one vacancy. */
internal data class ComparedName(
    val id: String,
    val expected: String?,
    val actual: String?,
) {
    val result = compareName(expected, actual)

    override fun toString() = "$id: название «${expected.orEmpty()}», ответ «${actual.orEmpty()}»"
}

/** Only analyses with facts have names. */
internal fun compareNames(set: TaskSet, results: List<RunResult>): List<ComparedName> {
    val names = results.filter { it.facts != null }.associate { it.id to it.name }
    return set.tasks.flatMap { task ->
        val expected = task.name
        val actual = names[task.id]
        if (expected == null || actual == null) return@flatMap emptyList()
        listOf(
            ComparedName(task.id, expected.title, actual.title),
            ComparedName(task.id, expected.company, actual.company),
        )
    }
}

/** Empty when no task has a known name. Only analyses with facts count: the others have no name at all. */
fun namesReport(set: TaskSet, results: List<RunResult>): String =
    buildString {
        val done = results.filter { it.facts != null }.associateBy { it.id }
        val pairs = set.tasks.mapNotNull { task -> task.name?.let { name -> done[task.id]?.let { name to it } } }
        if (pairs.isEmpty()) return@buildString
        val parts =
            listOf<Pair<String, (VacancyName) -> String?>>("название" to { it.title }, "компания" to { it.company })
        for ((label, get) in parts) {
            val answers = pairs.map { (name, result) -> Triple(result.id, get(name), get(result.name)) }
            val groups = answers.groupBy { (_, expected, actual) -> compareName(expected, actual) }
            val counts = NameResult.entries.associateWith { groups[it].orEmpty().size }
            appendLine(
                "$label: верно ${counts[NameResult.RIGHT]}, частично ${counts[NameResult.PART]}, " +
                    "пусто ${counts[NameResult.EMPTY]}, НЕВЕРНО ${counts[NameResult.WRONG]}",
            )
            for (result in listOf(NameResult.WRONG, NameResult.PART, NameResult.EMPTY)) {
                groups[result].orEmpty().forEach { (id, expected, actual) ->
                    appendLine("    $id: нужно «${expected.orEmpty()}», ответ «${actual.orEmpty()}»")
                }
            }
        }
    }
