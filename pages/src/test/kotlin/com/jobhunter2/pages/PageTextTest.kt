package com.jobhunter2.pages

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Test names start with the acceptance criterion from `docs/specs/002-vacancy-intake.md`. All pages are invented. */
class PageTextTest {
    private val description = "You will build an Android app for drivers with Kotlin and Compose. ".repeat(5).trim()

    @Test
    fun textLooksLikeThePage() {
        val html =
            """
            <head><title>Jobs</title></head>
            <nav><a href="/">All jobs</a></nav>
            <h1>Android
               Developer</h1><p>An<b>droid</b> 14,&nbsp;<i>remote</i>.<br>Full time</p>
            <ul><li>Kotlin</li><li><p>Compose</p></li></ul><span>B2B</span><span>Senior</span>
            <script>var secret = 1</script><style>p { color: red }</style><noscript>Turn on scripts</noscript>
            <footer>Privacy</footer>
            """
        assertEquals("Android Developer\nAndroid 14, remote.\nFull time\n- Kotlin\n- Compose\nB2B Senior", text(html))
    }

    @Test
    fun ac16_hiddenBlocksAreNotRead() {
        val html =
            """
            <p>Visible</p><p hidden>One</p><p style="color: red; DISPLAY : none">Two</p><div style="visibility:hidden">Three</div>
            <dialog>Four</dialog><template><p>Five</p></template><!-- Six -->
            """
        assertEquals("Visible", text(html))
    }

    @Test
    fun ac12_cardsOfOtherVacanciesAreDropped() {
        val html =
            """
            <main><h1>Android Developer</h1><p>$description</p><p>Read <a href="/about">about our team</a> first.</p></main>
            <a href="/2"><div><h3>Java Developer</h3><p>Office in Berlin</p></div></a>
            <a href="/3"><h3>QA Engineer</h3><span>90 PLN</span></a>
            """
        val text = text(html)
        assertContains(text, description)
        assertContains(text, "Read about our team first.")
        for (other in listOf("Java", "Berlin", "QA", "90 PLN")) assertFalse(other in text, other)
    }

    @Test
    fun ac12_sectionOfSimilarVacanciesIsDropped() {
        val titles =
            listOf(
                "Similar offers",
                "08 Podobne oferty",
                "Zobacz podobne oferty",
                "See also other jobs",
                "More jobs at Example",
                "Recommended jobs for you",
                "Inne oferty pracodawcy",
                "Related positions:",
            )
        for (title in titles) {
            val inBlock =
                """
                <div><h1>Android Developer</h1><p>$description</p></div>
                <section><div><h2>$title</h2></div><ul><li><a href="/2">Java Developer</a> Berlin</li></ul></section><p>Apply now</p>
                """
            val inRow =
                """
                <main><h1>Android Developer</h1><p>$description</p>
                <h2>$title</h2><p><a href="/2">Java Developer</a></p><p>Berlin</p><h2>How to apply</h2><p>Apply now</p></main>
                """
            for (html in listOf(inBlock, inRow)) {
                val text = text(html)
                assertContains(text, description, message = title)
                assertContains(text, "Apply now", message = title)
                for (other in listOf("Java", "Berlin", title)) assertFalse(other in text, "$title: $other")
            }
        }
    }

    @Test
    fun ordinaryTitlesAreNotSimilarVacancies() {
        val titles =
            listOf(
                "Other roles and responsibilities",
                "More about the offer",
                "What we offer",
                "Similar experience is a plus",
                "Our offer",
                "Oferty pracy",
                "Inne wymagania",
                "Other",
            )
        for (title in titles) {
            val text = text("<h1>Android Developer</h1><p>$description</p><h2>$title</h2><p>Only B2B</p>")
            assertContains(text, title)
            assertContains(text, "Only B2B", message = title)
        }
    }

    /** The other vacancies can stand before this one, in the same block. */
    @Test
    fun vacancyAfterTheSectionIsNotLost() {
        val similar = """<h2>Similar offers</h2><ul><li><a href="/2">Java Developer</a> Berlin</li></ul>"""
        val pages =
            listOf(
                "<main>$similar<h1>Android Developer</h1><p>$description</p></main>",
                "<div><aside>$similar</aside><div><h2>Android Developer</h2><p>$description</p></div></div>",
                "<div>$similar<section><h1>Android Developer</h1><p>$description</p></section></div>",
                "<div><div>$similar</div><h2>Android Developer</h2><p>$description</p></div>",
            )
        for (html in pages) assertEquals("Android Developer\n$description", text(html), html)
    }

    @Test
    fun ac12_cardsWithTheirOwnTitlesAreDropped() {
        val card = """<div><h3>Java Developer</h3><p>Berlin</p><a href="/2">Show</a></div>"""
        val vacancy = "<h1>Android Developer</h1><p>$description</p>"
        for (similar in listOf(
            "<h2>Similar offers</h2>$card$card",
            "<div><h2>Similar offers</h2></div><div>$card$card</div>",
        )) {
            assertEquals("Android Developer\n$description", text("<div>$vacancy</div><div>$similar</div>"), similar)
            assertEquals("Android Developer\n$description", text("<div>$vacancy$similar</div>"), similar)
        }
    }

    @Test
    fun ac14_visibleTextIsKeptNextToTheMarkup() {
        val posting = """{"@type": "JobPosting", "title": "Android Developer", "description": "$description"}"""
        val text = text("""<script type="application/ld+json">$posting</script><h1>Android</h1><p>Polish: C1</p>""")
        assertEquals("Android\nPolish: C1\nAndroid Developer\n$description", text)
    }

    @Test
    fun footerOfTheVacancyIsKept() {
        val html = "<article><h1>Android</h1><footer>Only B2B</footer></article><footer>Privacy</footer>"
        assertEquals("Android\nOnly B2B", text(html))
    }

    @Test
    fun ac15_listOfVacanciesIsKept() {
        val card = { n: Int ->
            """<a href="/$n"><div><h3>Developer $n</h3><p>Remote work in Poland, contract B2B</p></div></a>"""
        }
        val text = text("<h1>Jobs</h1>" + (1..10).joinToString("") { card(it) })
        assertContains(text, "Developer 1")
        assertContains(text, "Developer 10")
    }

    @Test
    fun ac13_markupGivesWhatIsNotVisible() {
        val html =
            """
            <script type="application/ld+json">
            {"@context": "https://schema.org", "@type": "JobPosting", "title": "Android Developer",
             "description": "<p>$description</p><p>Hidden &amp; important</p>", "jobLocationType": "TELECOMMUTE",
             "applicantLocationRequirements": {"@context": "https://schema.org", "@type": "Country", "name": "Poland"},
             "baseSalary": {"@type": "MonetaryAmount", "currency": "PLN",
                            "value": {"@type": "QuantitativeValue", "minValue": 150, "maxValue": 180, "unitText": "HOUR"}},
             "employmentType": ["CONTRACTOR", "FULL_TIME"], "identifier": "77", "datePosted": "2026-12-01"}
            </script>
            <h1>Android Developer</h1><p>$description</p>
            """
        assertEquals(
            listOf(
                "Android Developer",
                description,
                "Hidden & important",
                "jobLocationType: TELECOMMUTE",
                "applicantLocationRequirements: Poland",
                "employmentType: CONTRACTOR, FULL_TIME",
                "baseSalary: PLN 150 180 HOUR",
            ),
            text(html).lines(),
        )
    }

    @Test
    fun markupInOtherForms() {
        val posting = """{"@type": ["JobPosting"], "title": "Android Developer", "jobLocationType": "TELECOMMUTE"}"""
        for (json in listOf("[$posting]", """{"@graph": [{"@type": "Organization"}, $posting]}""")) {
            assertContains(text("""<script type="application/ld+json">$json</script><h1>Android</h1>"""), "TELECOMMUTE")
        }
        val escaped = """{"@type": "JobPosting", "description": "&lt;p&gt;First&lt;/p&gt;&lt;p&gt;Second&lt;/p&gt;"}"""
        assertEquals("First\nSecond", text("""<script type="application/ld+json">$escaped</script>"""))
        for (broken in listOf("{", "", "null", """{"@type": "Organization", "title": "Example"}""")) {
            assertEquals(
                "Visible",
                text("""<script type="application/ld+json">$broken</script><p>Visible</p>"""),
                broken,
            )
        }
    }

    @Test
    fun ac12_markupOfOtherVacanciesIsNotUsed() {
        val posting = {
            title: String,
            place: String,
            ->
            """{"@type": "JobPosting", "title": "$title", "jobLocation": "$place"}"""
        }
        val markup = "[${posting("Java Developer", "Berlin")}, ${posting("Android Developer", "Gdynia")}]"
        val script = """<script type="application/ld+json">$markup</script>"""
        assertEquals("Android Developer\njobLocation: Gdynia", text("$script<h1>Android Developer</h1>"))
        assertEquals("Our jobs", text("$script<h1>Our jobs</h1>"))
    }

    @Test
    fun ac25_pageWithoutTextIsEmpty() {
        for (html in listOf(
            "",
            """<div id="app"></div><script src="app.js"></script>""",
            "<p> … </p>",
        )) {
            assertEquals("", text(html))
        }
    }

    /** A page of a stranger must not stop the server. */
    @Test
    fun everyKindOfSpaceIsPlain() = assertEquals("160 – 180 PLN/h", text("<p>160&thinsp;–&#8239;180&nbsp; PLN/h</p>"))

    @Test
    fun strangePagesAreReadInTime() {
        val started = System.nanoTime()
        text("<div>".repeat(100_000) + "deep")
        text("<h2>Similar offers</h2>".repeat(50_000))
        text("""<a href="/1"><div>""".repeat(20_000) + "x")
        text("<p>" + "similar ".repeat(100_000))
        text("""<script type="application/ld+json">${"[".repeat(100_000)}</script>""")
        val deep = "[".repeat(100_000) + "]".repeat(100_000)
        text("""<script type="application/ld+json">{"@type": "JobPosting", "title": $deep}</script>""")
        val lines = (1..100_000).joinToString("") { "<p>line $it</p>" }
        val posting = """{"@type": "JobPosting", "description": "$lines"}"""
        text("""<script type="application/ld+json">$posting</script><p>${"visible ".repeat(400_000)}</p>""")
        text("""<script type="application/ld+json">$posting</script><p>Short</p>""")
        val seconds = (System.nanoTime() - started) / 1_000_000_000.0
        assertEquals(true, seconds < 10, "$seconds s")
    }

    private fun text(html: String) = htmlToText(html.toByteArray(), "UTF-8", "https://jobs.example.com/1")
}
