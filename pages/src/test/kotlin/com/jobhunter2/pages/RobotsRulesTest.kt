package com.jobhunter2.pages

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.measureTime

/** RFC 9309. */
class RobotsRulesTest {
    @Test
    fun longestRuleWins() {
        val rules =
            rules(
                "User-agent: *\nDisallow: /jobs\nAllow: /jobs/view\nDisallow: /jobs/view/private\n" +
                    "Allow: /same\nDisallow: /same",
            )
        assertEquals(
            listOf(false, true, false, true, true),
            listOf("/jobs", "/jobs/view/1", "/jobs/view/private/1", "/other", "/same").map(rules::allows),
        )
    }

    @Test
    fun starsAndTheEndOfTheAddress() {
        val rules =
            rules("User-agent: *\nDisallow: /*.pdf$\nDisallow: /*/apply\nDisallow: /exact$\nDisallow: /*?page=*&all")
        val closed = listOf("/a/b.pdf", "/offer/1/apply/now", "/exact", "/list?page=2&all=1")
        val open = listOf("/a/b.pdf?x=1", "/apply", "/exact/1", "/list?page=2")
        for (path in closed) assertFalse(rules.allows(path), path)
        for (path in open) assertTrue(rules.allows(path), path)
    }

    @Test
    fun ownGroupReplacesTheCommonOne() {
        val text =
            "User-agent: *\nDisallow: /\n\nUser-agent: other-bot\n" +
                "User-Agent: Vacancy-Reader/2.0 # us\nDisallow: /admin"
        assertTrue(rules(text).allows("/offer"))
        assertFalse(rules(text).allows("/admin"))
        assertFalse(RobotsRules.parse(text, "somebody").allows("/offer"))
    }

    @Test
    fun rulesForOthersAreNotForUs() {
        assertTrue(rules("User-agent: badbot\nDisallow: /").allows("/offer"))
        assertTrue(rules("User-agent: vacancy-reader-pro\nDisallow: /").allows("/offer"))
    }

    @Test
    fun emptyAndBrokenFilesAllowEverything() {
        for (text in listOf(
            "",
            "User-agent: *\nDisallow:",
            "<html><p>Not: found</p></html>",
            "Disallow: /",
            "\u0000\uFFFD: :\n::",
        )) {
            assertTrue(rules(text).allows("/offer"), text)
        }
        assertFalse(rules("\uFEFFuser-agent:*\r\nDISALLOW : /offer\r\n").allows("/offer"))
    }

    @Test
    fun sameAddressInDifferentEncodings() {
        val rules = rules("User-agent: *\nDisallow: /og%c5%82oszenia\nDisallow: /praca/łódź\nDisallow: /%7Euser")
        for (path in listOf(
            "/og%C5%82oszenia/1",
            "/praca/%C5%82%C3%B3d%C5%BA",
            "/~user",
        )) {
            assertFalse(rules.allows(path), path)
        }
        assertTrue(rules.allows("/100%"))
    }

    @Test
    fun manyStarsAreNotSlow() {
        val rules = rules("User-agent: *\nDisallow: /" + "*a".repeat(2_000) + "b$")
        val path = "/" + "a".repeat(2_000)
        assertTrue(measureTime { assertTrue(rules.allows(path)) }.inWholeMilliseconds < 1_000)
    }

    private fun rules(text: String) = RobotsRules.parse(text, "vacancy-reader")
}
