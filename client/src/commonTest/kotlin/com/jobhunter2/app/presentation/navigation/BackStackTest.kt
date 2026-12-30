package com.jobhunter2.app.presentation.navigation

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackStackTest {
    private val stack = mutableListOf<Screen>(Applications)

    /** Android keeps the open screens over an update of the app. The new version must know their old names. */
    @Test
    fun `a saved screen has the name that it always had`() {
        val screens =
            listOf(Applications, Profile, Paste(), Sending("k"), SignIn, EditCriteria, EditCv, Privacy, Analysis("v"))
        val names =
            screens.map {
                Json
                    .encodeToJsonElement(
                        Screen.serializer(),
                        it,
                    ).jsonObject["type"]
                    ?.jsonPrimitive
                    ?.content
            }
        assertEquals(
            listOf(
                "Applications",
                "Profile",
                "Paste",
                "Sending",
                "SignIn",
                "EditCriteria",
                "EditCv",
                "Privacy",
                "Analysis",
            ).map { "com.jobhunter2.app.navigation.$it" },
            names,
        )
    }

    @Test
    fun `another tab opens above the first screen`() {
        stack.openTab(Profile)
        assertEquals(listOf<Screen>(Applications, Profile), stack)
        stack.back()
        assertEquals(listOf<Screen>(Applications), stack)
    }

    @Test
    fun `tabs do not pile up`() {
        repeat(3) {
            stack.openTab(Profile)
            stack.openTab(Applications)
        }
        stack.openTab(Profile)
        assertEquals(listOf<Screen>(Applications, Profile), stack)
    }

    @Test
    fun `a double tap opens one screen`() {
        stack.open(Paste())
        stack.open(Paste())
        assertEquals(listOf<Screen>(Applications, Paste()), stack)
    }

    @Test
    fun `the first screen stays even after a quick second back`() {
        stack.open(Paste())
        stack.back()
        stack.back()
        assertEquals(listOf<Screen>(Applications), stack)
    }

    @Test
    fun `an analysis takes the place of the form`() {
        stack.open(Paste())
        stack.replaceWith(Analysis("v1"))
        assertEquals(listOf<Screen>(Applications, Analysis("v1")), stack)
    }

    /** The form asked for a sign-in, and after it there are still no criteria. */
    @Test
    fun `the form that is already there does not open twice`() {
        stack.open(EditCriteria)
        stack.open(SignIn)
        stack.replaceWith(EditCriteria)
        assertEquals(listOf<Screen>(Applications, EditCriteria), stack)
    }

    /** After "Share" there is nothing under the first screen, so "Back" leaves the app (spec 002, FR-18). */
    @Test
    fun `an analysis takes the place of the only screen`() {
        val shared = mutableListOf<Screen>(Sending("key"))
        shared.replaceWith(Analysis("v1"))
        assertEquals(listOf<Screen>(Analysis("v1")), shared)
    }

    /** Spec 005, AC-20. The new person came through the sign-in of this window, and it stays until it is done. */
    @Test
    fun `the screens of the old person close and the others stay`() {
        val stack = mutableListOf<Screen>(Applications, Profile, EditCv, SignIn)
        assertTrue(stack.closePersonal())
        assertEquals(listOf<Screen>(Applications, Profile, SignIn), stack)
    }

    @Test
    fun `a window that is only about the old person has to close`() {
        val shared = mutableListOf<Screen>(Sending("key"), EditCriteria)
        assertFalse(shared.closePersonal())
        assertEquals(2, shared.size)
    }
}
