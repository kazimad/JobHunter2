package com.jobhunter2.app.navigation

import androidx.navigation3.runtime.NavKey
import com.jobhunter2.app.paste.PasteProblem
import kotlinx.serialization.Serializable

@Serializable
sealed interface Screen : NavKey {
    /** It holds something of one person, so it closes when another one comes (spec 005, FR-14 and FR-17). */
    val isPersonal: Boolean get() = true
}

/** Shows only what is in the database, so it empties together with it. */
@Serializable
data object Applications : Screen {
    override val isPersonal get() = false
}

/** Asks the server again when another person comes. */
@Serializable
data object Profile : Screen {
    override val isPersonal get() = false
}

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

/** The sign-in with Google (spec 005, FR-1). */
@Serializable
data object SignIn : Screen {
    override val isPersonal get() = false
}

/** The form with the criteria (spec 004, FR-1). */
@Serializable
data object EditCriteria : Screen

/** The text of the CV (spec 004, FR-12). */
@Serializable
data object EditCv : Screen

/** What the app keeps about the user and where it goes (spec 004, FR-26). */
@Serializable
data object Privacy : Screen {
    override val isPersonal get() = false
}

@Serializable
data class Analysis(
    val vacancyId: String,
) : Screen
