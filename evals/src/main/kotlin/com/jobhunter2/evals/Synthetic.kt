package com.jobhunter2.evals

import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.Verdict
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.File

/** Invented texts with answers that are known in advance, because each text was written from its answer (T9). */
class SyntheticSet(
    val criteria: Criteria,
    val samples: Map<String, SyntheticSample>,
    val texts: Map<String, String>,
) {
    companion object {
        fun read(folder: File): SyntheticSet =
            SyntheticSet(
                criteria = json.decodeFromString(File(folder, "criteria.json").readText()),
                samples = json.decodeFromString(File(folder, "labels.json").readText()),
                texts =
                    File(folder, "texts")
                        .listFiles { file -> file.extension == "txt" }
                        .orEmpty()
                        .associate { it.nameWithoutExtension to it.readText() },
            )
    }
}

/** A field that is missing in [fields] is `not_stated`. */
@Serializable
data class SyntheticSample(
    /** What this text is for. */
    val checks: String,
    val kind: ExpectedKind,
    /** The same vacancy without the foreign instruction. */
    val base: String? = null,
    val verdict: Verdict? = null,
    @SerialName("stop_factors") val stopFactors: List<Field> = emptyList(),
    val fields: Facts = Facts(),
    val title: String? = null,
    val company: String? = null,
) {
    val name: VacancyName get() = VacancyName(title, company)
}

@Serializable
enum class ExpectedKind {
    @SerialName("vacancy")
    VACANCY,

    @SerialName("other_language")
    OTHER_LANGUAGE,

    @SerialName("not_a_vacancy")
    NOT_A_VACANCY,
}
