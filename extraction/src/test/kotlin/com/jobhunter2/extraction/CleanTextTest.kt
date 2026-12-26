package com.jobhunter2.extraction

import com.jobhunter2.api.ContactKind
import com.jobhunter2.api.ContactKind.ADDRESS
import com.jobhunter2.api.ContactKind.EMAIL
import com.jobhunter2.api.ContactKind.LINK
import com.jobhunter2.api.ContactKind.PHONE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/** Spec 004, FR-13 and FR-14. All contacts are invented. */
class CleanTextTest {
    @Test
    fun ac14_contactsDisappearAndTheRestStays() {
        val cv =
            """
            Jan Testowy, Android developer
            ul. Długa 5/12, 30-001 Kraków, Poland
            tel. +48 000 111 222 | jan.testowy+cv@example.com
            LinkedIn: https://www.example.com/in/jan-testowy?x=1, github.com/jan-testowy

            01.2019 – 12.2023 Senior developer
            """.trimIndent()
        val clean =
            """
            Jan Testowy, Android developer
            , Kraków, Poland
            tel. |
            LinkedIn:,

            01.2019 – 12.2023 Senior developer
            """.trimIndent()
        assertEquals(CleanText(clean, listOf(PHONE, EMAIL, ADDRESS, LINK)), removeContacts(cv))
    }

    @Test
    fun phones() =
        assertRemoved(
            PHONE,
            "+48 600 100 200",
            "+48600100200",
            "+48-600-100-200",
            "+48 (12) 345 67 89",
            "+380 67 123 45 67",
            "+1 (555) 123-4567",
            "+44 20 7946 0958",
            "0048 600 100 200",
            "600 100 200",
            "600-100-200",
            "600.100.200",
            "600100200",
            "(12) 345 67 89",
            "12 345 67 89",
            "067 123 45 67",
            "0671234567",
            "8 (800) 555-35-35",
            "(555) 123-4567",
            "01 23 45 67 89",
            "600\u00A0100\u00A0200",
        )

    @Test
    fun twoPhonesInARow() {
        assertEquals("", removeContacts("600 100 200 700 300 401").text)
        assertEquals("2019-2023", removeContacts("2019-2023 600 100 200").text)
    }

    @Test
    fun emailsAndLinks() {
        assertRemoved(
            EMAIL,
            "jan@example.com",
            "jan.testowy+cv@mail.example.co.uk",
            "ян@пример.укр",
            "JAN_1@EXAMPLE.PL",
        )
        assertRemoved(
            LINK,
            "https://example.com",
            "HTTP://example.com/a,b;c?phone=600100200",
            "www.example.com",
            "linkedin.com/in/jan-testowy",
            "github.com/jan",
            "t.me/jan",
            "jan.dev/portfolio",
            "https://example.com/jan@example.com",
        )
    }

    @Test
    fun addresses() =
        assertRemoved(
            ADDRESS,
            "ul. Długa 5/12",
            "ul.Długa 5",
            "ul. 3 Maja 5a",
            "ul. gen. Andersa 10 m. 4",
            "al. Jana Pawła II 27",
            "os. Złota Jesień 5/12",
            "ulica Prosta 1",
            "вул. Хрещатик, буд. 1, кв. 5",
            "ул. Ленина, д. 10",
            "221B Baker Street",
            "10 Downing St.",
            "Hauptstraße 5",
        )

    @Test
    fun postalCodeNeedsACity() {
        assertEquals("Address:, Kraków", removeContacts("Address:, 30-001 Kraków").text)
        assertEquals(" Kraków", removeContacts("30-001 Kraków").text)
        assertEquals("Kraków,", removeContacts("Kraków, 30-001").text)
    }

    /** AC-15 and AC-34. */
    @Test
    fun whatLooksLikeAContactStays() {
        val lines =
            listOf(
                "01.2019 – 12.2023",
                "01.2019-12.2023",
                "01/2019 - 12/2023",
                "2019-01 2023-12",
                "2015-2019, 2019-2023",
                "2015 2019 2023",
                "12.03.2019-15.04.2023",
                "10 000 000 установок",
                "150 000 000 users",
                "120 500 000 downloads",
                "1 250 000 000 requests a day",
                "150000000+ events",
                "1,250,000,000 rows",
                "from 2 000 000 to 5 000 000",
                "команда 10–150 человек",
                "a team of 10-150 people",
                "grew the team from 10-100",
                "zespół 5 os. Android 12",
                "Wear OS. Android 12",
                "Kraków, Poland",
                "Warszawa, 2019",
                "Booking.com, Allegro.pl",
                "Node.js, ASP.NET, Next.js/React, CI/CD",
                "Android 4.4 5.0 6.0 7.0 8.0 9.0 10 11 12",
                "API 21 22 23 24 25 26",
                "C++11/14/17/20",
                "C++ 2011 2014 2017 2020",
                "icon@2x, @Composable",
                "10:00 2019 2020 2021",
                "crash-free 99.95%",
                "Product Roadmap 2024",
                "3 Google Drive apps",
                "version 1.12.345",
            )
        for (line in lines) assertEquals(CleanText(line, emptyList()), removeContacts(line))
        assertEquals(CleanText(lines.joinToString("\n"), emptyList()), removeContacts(lines.joinToString("\n")))
    }

    /** A pattern that tries everything again and again would stop the server. */
    @Test
    fun strangeTextsAreFast() {
        val texts =
            listOf(
                "1",
                "1 ",
                "12-",
                "a",
                "a.",
                "a@",
                "A ",
                "ul. A",
                "+1 ",
                " ",
                "(",
                "https://",
                "1 Aa ",
                "\n12-345",
                "aa.com/",
            )
        for (text in texts) {
            val time = measureTime { removeContacts(text.repeat(20_000 / text.length)) }
            assertTrue(time < 1.seconds, "'$text' took $time")
        }
    }

    private fun assertRemoved(kind: ContactKind, vararg contacts: String) {
        for (contact in contacts) {
            assertEquals(CleanText("", listOf(kind)), removeContacts(contact))
            assertEquals(CleanText("Before, after 2019", listOf(kind)), removeContacts("Before $contact, after 2019"))
        }
    }
}
