package com.jobhunter2.pages

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** Spec 002, FR-17. */
class LinkKeyTest {
    @Test
    fun advertisingMarksAndAnchorsDoNotMatter() {
        val same =
            listOf(
                "https://jobs.example.com/offer/1?id=7",
                "https://JOBS.example.com:443/offer/1?id=7#apply",
                "https://jobs.example.com/offer/1?utm_source=x&id=7&UTM_campaign=y&fbclid=1&gclid=2",
            )
        assertEquals(1, same.map(::linkKey).distinct().size)
        assertEquals("https://jobs.example.com/offer", linkKey("https://jobs.example.com/offer?utm_source=x"))
    }

    @Test
    fun otherParametersMatter() {
        assertNotEquals(linkKey("https://example.com/offer?id=1"), linkKey("https://example.com/offer?id=2"))
        assertNotEquals(linkKey("https://example.com/1"), linkKey("https://example.com/2"))
    }

    @Test
    fun brokenLinkHasNoKey() {
        for (link in listOf(
            "https://",
            "ftp://example.com/1",
            "https://example.com/" + "a".repeat(2_000),
        )) {
            assertNull(linkKey(link))
        }
    }
}
