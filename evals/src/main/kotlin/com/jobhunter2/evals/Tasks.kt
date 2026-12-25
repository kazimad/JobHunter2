package com.jobhunter2.evals

import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Facts
import java.io.File

/** One text and the right answer for it. */
data class Task(
    val id: String,
    val text: String,
    val kind: ExpectedKind,
    val facts: Facts,
    /** Null when the right answer is not known. */
    val name: VacancyName? = null,
)

data class TaskSet(
    val tasks: List<Task>,
    val criteria: Criteria,
)

/** The 30 real vacancies. They are private and exist only on the owner's computer. */
fun readReferenceSet(folder: File): TaskSet {
    // Made by `build_links.py`. The other numbers of the report do not need it.
    val names =
        File(folder, "names.json").takeIf { it.exists() }?.let {
            json.decodeFromString<Map<String, VacancyName>>(it.readText())
        }
    return TaskSet(
        tasks =
            json
                .decodeFromString<Map<String, Label>>(File(folder, "labels.json").readText())
                .filterValues { it.checked }
                .map { (id, label) ->
                    val text = File(folder, "vacancies/$id.txt").readText()
                    Task(id, text, ExpectedKind.VACANCY, label.facts(), names?.get(id))
                },
        criteria = json.decodeFromString(File(folder, "criteria.json").readText()),
    )
}

fun SyntheticSet.toTaskSet(): TaskSet =
    TaskSet(
        tasks = samples.map { (id, sample) -> Task(id, texts.getValue(id), sample.kind, sample.fields, sample.name) },
        criteria = criteria,
    )
