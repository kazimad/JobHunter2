package com.jobhunter2.app.navigation

import androidx.navigation3.runtime.NavKey
import com.jobhunter2.app.paste.PasteProblem
import kotlinx.serialization.Serializable

@Serializable
sealed interface Screen : NavKey

@Serializable
data object Applications : Screen

@Serializable
data object Profile : Screen

/** A field for a text. [key] is a saved vacancy whose text needs a correction. */
@Serializable
data class Paste(
    val key: String? = null,
    val problem: PasteProblem? = null,
) : Screen

/** A vacancy that is still on the phone (spec 002, FR-3). */
@Serializable
data class Sending(
    val key: String,
) : Screen

/** The token for the server (spec 004, FR-18). */
@Serializable
data object Connection : Screen

/** The form with the criteria (spec 004, FR-1). */
@Serializable
data object EditCriteria : Screen

/** The text of the CV (spec 004, FR-12). */
@Serializable
data object EditCv : Screen

/** What the app keeps about the user and where it goes (spec 004, FR-26). */
@Serializable
data object Privacy : Screen

@Serializable
data class Analysis(
    val vacancyId: String,
) : Screen
