package com.jobhunter2.app.presentation.navigation

import com.jobhunter2.app.presentation.paste.PasteProblem
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Android keeps the open screens while the app is closed, also over an update. So their names there are the old ones of the classes. */
@Serializable
sealed interface Screen {
    /** It holds something of one person, so it closes when another one comes (spec 005, FR-14 and FR-17). */
    val isPersonal: Boolean get() = true
}

/** Shows only what is in the database, so it empties together with it. */
@Serializable
@SerialName("com.jobhunter2.app.navigation.Applications")
data object Applications : Screen {
    override val isPersonal get() = false
}

/** Asks the server again when another person comes. */
@Serializable
@SerialName("com.jobhunter2.app.navigation.Profile")
data object Profile : Screen {
    override val isPersonal get() = false
}

/** A field for a text. [key] is a saved vacancy whose text needs a correction. */
@Serializable
@SerialName("com.jobhunter2.app.navigation.Paste")
data class Paste(
    val key: String? = null,
    val problem: PasteProblem? = null,
) : Screen

/** A vacancy that is still on the phone (spec 002, FR-3). */
@Serializable
@SerialName("com.jobhunter2.app.navigation.Sending")
data class Sending(
    val key: String,
) : Screen

/** The sign-in with Google (spec 005, FR-1). */
@Serializable
@SerialName("com.jobhunter2.app.navigation.SignIn")
data object SignIn : Screen {
    override val isPersonal get() = false
}

/** The form with the criteria (spec 004, FR-1). */
@Serializable
@SerialName("com.jobhunter2.app.navigation.EditCriteria")
data object EditCriteria : Screen

/** The text of the CV (spec 004, FR-12). */
@Serializable
@SerialName("com.jobhunter2.app.navigation.EditCv")
data object EditCv : Screen

/** What the app keeps about the user and where it goes (spec 004, FR-26). */
@Serializable
@SerialName("com.jobhunter2.app.navigation.Privacy")
data object Privacy : Screen {
    override val isPersonal get() = false
}

@Serializable
@SerialName("com.jobhunter2.app.navigation.Analysis")
data class Analysis(
    val vacancyId: String,
) : Screen
