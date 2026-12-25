@file:OptIn(ExperimentalSerializationApi::class)

package com.jobhunter2.api

import com.jobhunter2.analysis.Criteria
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/** The answer of `GET /profile` and `PUT /profile`. */
@Serializable
data class Profile(
    /** Null when only the CV was saved. Without criteria there are no verdicts (spec 004, FR-3). */
    val criteria: Criteria? = null,
    /** Without contacts: the server removed them before it saved the text. */
    val cv: String? = null,
    @SerialName("updated_at") val updatedAt: Instant,
    /** Only after `PUT`: how many vacancies have another verdict now. */
    @SerialName("changed_verdicts") val changedVerdicts: Int? = null,
    /** Only after `PUT`. */
    @SerialName("removed_from_cv") val removedFromCv: List<ContactKind>? = null,
)

/** The body of `PUT /profile`. An absent field changes nothing. */
@Serializable
data class ProfileUpdate(
    /** Replaced as a whole. */
    val criteria: Criteria? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val cv: Change<String> = Change.Keep,
)

/** What the server removes from a CV (spec 004, FR-13). */
@Serializable
enum class ContactKind {
    @SerialName("phone")
    PHONE,

    @SerialName("email")
    EMAIL,

    /** The street with the house and the postal code. The city and the country stay. */
    @SerialName("address")
    ADDRESS,

    @SerialName("link")
    LINK,
}
