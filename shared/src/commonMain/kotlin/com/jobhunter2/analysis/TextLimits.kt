package com.jobhunter2.analysis

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** How many characters a vacancy text may have (FR-1). The server checks it, the app may use it for a hint in a form. */
val VACANCY_TEXT_LENGTH = 200..20_000

@Serializable
enum class TextError {
    @SerialName("text_too_short")
    TOO_SHORT,

    @SerialName("text_too_long")
    TOO_LONG,
}
