package com.jobhunter2.app.navigation

import androidx.navigation3.runtime.NavKey
import kotlin.test.Test
import kotlin.test.assertEquals

class BackStackTest {
    private val stack = mutableListOf<NavKey>(Applications)

    @Test
    fun `another tab opens above the first screen`() {
        stack.openTab(Profile)
        assertEquals(listOf<NavKey>(Applications, Profile), stack)
        stack.back()
        assertEquals(listOf<NavKey>(Applications), stack)
    }

    @Test
    fun `tabs do not pile up`() {
        repeat(3) {
            stack.openTab(Profile)
            stack.openTab(Applications)
        }
        stack.openTab(Profile)
        assertEquals(listOf<NavKey>(Applications, Profile), stack)
    }

    @Test
    fun `a double tap opens one screen`() {
        stack.open(Paste())
        stack.open(Paste())
        assertEquals(listOf<NavKey>(Applications, Paste()), stack)
    }

    @Test
    fun `the first screen stays even after a quick second back`() {
        stack.open(Paste())
        stack.back()
        stack.back()
        assertEquals(listOf<NavKey>(Applications), stack)
    }

    @Test
    fun `an analysis takes the place of the form`() {
        stack.open(Paste())
        stack.replaceWith(Analysis("v1"))
        assertEquals(listOf<NavKey>(Applications, Analysis("v1")), stack)
    }

    /** The form asked for a token, and after it there are still no criteria. */
    @Test
    fun `the form that is already there does not open twice`() {
        stack.open(EditCriteria)
        stack.open(Connection)
        stack.replaceWith(EditCriteria)
        assertEquals(listOf<NavKey>(Applications, EditCriteria), stack)
    }

    /** After "Share" there is nothing under the first screen, so "Back" leaves the app (spec 002, FR-18). */
    @Test
    fun `an analysis takes the place of the only screen`() {
        val shared = mutableListOf<NavKey>(Sending("key"))
        shared.replaceWith(Analysis("v1"))
        assertEquals(listOf<NavKey>(Analysis("v1")), shared)
    }
}
