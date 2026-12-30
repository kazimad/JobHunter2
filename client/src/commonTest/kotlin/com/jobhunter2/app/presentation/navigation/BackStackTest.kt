package com.jobhunter2.app.navigation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackStackTest {
    private val stack = mutableListOf<Screen>(Applications)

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
