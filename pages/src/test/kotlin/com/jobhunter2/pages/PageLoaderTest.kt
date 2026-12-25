package com.jobhunter2.pages

import com.jobhunter2.api.PageProblem
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ProxySelector
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.zip.GZIPOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Test names start with the acceptance criterion from `docs/specs/002-vacancy-intake.md`. The site is on this computer. */
class PageLoaderTest {
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val requests = ConcurrentLinkedQueue<String>()
    private val headers = ConcurrentLinkedQueue<Map<String, List<String>>>()
    private val threads = Executors.newCachedThreadPool()
    private val pages = mutableMapOf<String, HttpExchange.() -> Unit>()
    private val site =
        HttpServer.create(InetSocketAddress(loopback, 0), 0).apply {
            executor = threads
            createContext("/") { exchange ->
                val address = exchange.requestHeaders.getFirst("Host").substringBefore(':') + exchange.requestURI
                requests += address
                headers += exchange.requestHeaders.toMap()
                exchange.use { (pages[address] ?: { answer(404) })(it) }
            }
            start()
        }
    private val port = site.address.port
    private val page = "<h1>Android Developer</h1><p>We work remotely.</p>"

    /** `internal.example.com` has an internal address, `nowhere.example.com` has none, other names lead to [site]. */
    private val dns =
        object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                when (hostname) {
                    "internal.example.com" -> listOf(InetAddress.getByName("10.0.0.1"))
                    "nowhere.example.com" -> throw UnknownHostException(hostname)
                    else -> listOf(loopback)
                }
        }

    @AfterTest
    fun stop() {
        site.stop(0)
        threads.shutdownNow()
    }

    @Test
    fun ac1_ac22_pageIsLoadedOnce() {
        pages["jobs.example.com/offer/1?id=2"] = { answer(200, page) }
        val loaded = load("http://jobs.example.com:$port/offer/1?id=2#apply")

        assertEquals("Android Developer\nWe work remotely.", loaded.text)
        assertNull(loaded.problem)
        assertEquals("jobs.example.com", loaded.site)
        assertEquals(page.length.toLong(), loaded.sizeBytes)
        assertEquals(listOf("jobs.example.com/robots.txt", "jobs.example.com/offer/1?id=2"), requests.toList())
        for (request in headers) {
            assertEquals(listOf("vacancy-reader/0.1"), request["User-agent"])
            assertTrue(
                request.keys.none {
                    it.equals("Cookie", ignoreCase = true) ||
                        it.equals("Referer", ignoreCase = true)
                },
            )
        }
    }

    @Test
    fun ac5_refusalIsNotRepeated() {
        val answers =
            mapOf(
                401 to PageProblem.BLOCKED,
                403 to PageProblem.BLOCKED,
                429 to PageProblem.BLOCKED,
                404 to PageProblem.NOT_FOUND,
                410 to PageProblem.NOT_FOUND,
                500 to PageProblem.SITE_ERROR,
                503 to PageProblem.SITE_ERROR,
                418 to PageProblem.SITE_ERROR,
            )
        for ((code, problem) in answers) {
            requests.clear()
            pages["code$code.example.com/1"] = { answer(code, page, "Retry-After" to "0", "Set-Cookie" to "a=b") }
            assertEquals(problem, load("http://code$code.example.com:$port/1").problem, "$code")
            assertEquals(1, requests.count { it.endsWith("/1") }, "$code")
        }
        pages["bots.example.com/1"] = { answer(503, page, "cf-mitigated" to "challenge") }
        assertEquals(PageProblem.BLOCKED, load("http://bots.example.com:$port/1").problem)
    }

    /** The real rules of the server: this computer and internal networks are closed however the address is written. */
    @Test
    fun ac7_internalAddressIsNotOpened() {
        val hosts =
            listOf(
                "localhost",
                "127.0.0.1",
                "[::1]",
                "[::ffff:127.0.0.1]",
                "[::ffff:7f00:1]",
                "2130706433",
                "0x7f.1",
                "127.1",
                "0.0.0.0",
                "10.0.0.1",
                "169.254.169.254",
                "[fd00::1]",
                "[64:ff9b::7f00:1]",
            )
        PageLoader(InetAddress::isPublic, Dns.SYSTEM, ports = null, timeLimit = 5.seconds).use { loader ->
            for (host in hosts) {
                val loaded = runBlocking { loader.load("http://$host:$port/1") }
                assertEquals(PageProblem.BAD_LINK, loaded.problem, host)
                assertTrue(loaded.durationMs < 2_000, "$host: ${loaded.durationMs} ms")
            }
        }
        assertEquals(emptyList(), requests.toList())
    }

    @Test
    fun ac8_redirectToAnInternalAddress() {
        val targets =
            listOf(
                "http://10.0.0.1/1",
                "http://internal.example.com:$port/1",
                "http://[::1]:$port/1",
                "file:///etc/passwd",
            )
        for ((index, target) in targets.withIndex()) {
            pages["go$index.example.com/1"] = { answer(302, "", "Location" to target) }
            assertEquals(PageProblem.BAD_LINK, load("http://go$index.example.com:$port/1").problem, target)
        }
        assertEquals(targets.size * 2, requests.size)
    }

    @Test
    fun ac9_nameWithAnInternalAddress() {
        assertEquals(PageProblem.BAD_LINK, load("http://internal.example.com:$port/1").problem)
        assertEquals(PageProblem.BAD_LINK, load("http://nowhere.example.com:$port/1").problem)
        assertEquals(emptyList(), requests.toList())
    }

    /** Through a proxy only its own address would be checked. */
    @Test
    fun systemProxyIsNotUsed() {
        pages["jobs.example.com/1"] = { answer(200, page) }
        val before = ProxySelector.getDefault()
        ProxySelector.setDefault(ProxySelector.of(InetSocketAddress(loopback, 1)))
        try {
            assertNull(load("http://jobs.example.com:$port/1").problem)
        } finally {
            ProxySelector.setDefault(before)
        }
    }

    @Test
    fun strangeLinksAreBadLinks() {
        val links =
            listOf(
                "https://",
                "http://me:secret@jobs.example.com:$port/1",
                "http://jobs.example.com:$port/" + "a".repeat(2_000),
            )
        for (link in links) assertEquals(PageProblem.BAD_LINK, load(link).problem, link)
        // The real server opens only the usual ports.
        PageLoader({ true }, dns, ports = setOf(80, 443)).use {
            assertEquals(PageProblem.BAD_LINK, runBlocking { it.load("http://jobs.example.com:$port/1") }.problem)
        }
        assertEquals(emptyList(), requests.toList())
    }

    @Test
    fun ac10_hugePageIsNotReadToTheEnd() {
        val zipped =
            ByteArrayOutputStream().also { out ->
                GZIPOutputStream(out).use { it.write(ByteArray(6_000_000) { 'a'.code.toByte() }) }
            }
        pages["zip.example.com/1"] = { answer(200, zipped.toByteArray(), "Content-Encoding" to "gzip") }
        assertEquals(PageProblem.TOO_LARGE, load("http://zip.example.com:$port/1").problem)

        var sent = 0L
        pages["endless.example.com/1"] = {
            responseHeaders.add("Content-Type", "text/html")
            sendResponseHeaders(200, 0)
            try {
                while (sent < 500_000_000) responseBody.write(ByteArray(64_000)).also { sent += 64_000 }
            } catch (_: IOException) {
                // The reader has closed the connection.
            }
        }
        assertEquals(PageProblem.TOO_LARGE, load("http://endless.example.com:$port/1").problem)
        assertTrue(sent < 50_000_000, "$sent")
    }

    @Test
    fun ac11_silentSiteIsAnError() {
        pages["silent.example.com/1"] = { Thread.sleep(3_000) }
        pages["slow.example.com/1"] = {
            responseHeaders.add("Content-Type", "text/html")
            sendResponseHeaders(200, 0)
            runCatching {
                repeat(
                    60,
                ) { responseBody.write('a'.code).also { responseBody.flush() }.also { Thread.sleep(50) } }
            }
        }
        for (name in listOf("silent", "slow")) {
            val loaded = load("http://$name.example.com:$port/1", timeLimit = 300.milliseconds)
            assertEquals(PageProblem.SITE_ERROR, loaded.problem, name)
            assertTrue(loaded.durationMs in 250..1_500, "$name: ${loaded.durationMs} ms")
        }
    }

    @Test
    fun ac17_otherFilesAreNotRead() {
        for (type in listOf("application/pdf", "image/png", "application/json")) {
            pages["files.example.com/1"] = { answer(200, page, "Content-Type" to type) }
            assertEquals(PageProblem.UNSUPPORTED_CONTENT, load("http://files.example.com:$port/1").problem, type)
        }
        for (type in listOf("text/plain", "text/markdown; charset=utf-8")) {
            pages["files.example.com/1"] = { answer(200, "Praca <zdalna> & biuro", "Content-Type" to type) }
            assertEquals("Praca <zdalna> & biuro", load("http://files.example.com:$port/1").text)
        }
    }

    @Test
    fun encodingOfThePage() {
        val text = "Wymagana znajomość języka"
        pages["header.example.com/1"] =
            { answer(200, text.toByteArray(charset("ISO-8859-2")), "Content-Type" to "text/html; charset=iso-8859-2") }
        pages["meta.example.com/1"] =
            { answer(200, "<meta charset=windows-1250>$text".toByteArray(charset("windows-1250"))) }
        for (name in listOf("header", "meta")) assertEquals(text, load("http://$name.example.com:$port/1").text, name)
    }

    @Test
    fun ac26_ac27_robotsTxtIsRespected() {
        pages["closed.example.com/robots.txt"] =
            { answer(200, "User-agent: *\nDisallow: /offer", "Content-Type" to "text/plain") }
        pages["closed.example.com/offer/1"] = { answer(200, page) }
        pages["closed.example.com/open/1"] = { answer(200, page) }
        assertEquals(PageProblem.FORBIDDEN_BY_SITE, load("http://closed.example.com:$port/offer/1").problem)
        assertEquals(listOf("closed.example.com/robots.txt"), requests.toList())
        assertNull(load("http://closed.example.com:$port/open/1").problem)

        requests.clear()
        pages["broken.example.com/robots.txt"] = { answer(500) }
        assertEquals(PageProblem.SITE_ERROR, load("http://broken.example.com:$port/1").problem)
        assertEquals(listOf("broken.example.com/robots.txt"), requests.toList())
    }

    @Test
    fun ac33_redirectToASiteThatIsClosed() {
        pages["short.example.com/1"] = { answer(301, "", "Location" to "http://closed.example.com:$port/offer/1") }
        pages["closed.example.com/robots.txt"] = { answer(200, "User-agent: *\nDisallow: /") }
        val loaded = load("http://short.example.com:$port/1")
        assertEquals(PageProblem.FORBIDDEN_BY_SITE to "closed.example.com", loaded.problem to loaded.site)
        assertTrue("closed.example.com/offer/1" !in requests)
    }

    @Test
    fun fiveRedirectsAreEnough() {
        for (step in 0..9) pages["loop.example.com/$step"] = { answer(302, "", "Location" to "/${step + 1}") }
        pages["loop.example.com/5"] = { answer(200, page) }
        assertNull(load("http://loop.example.com:$port/0").problem)
        requests.clear()
        pages["loop.example.com/5"] = { answer(302, "", "Location" to "/6") }
        assertEquals(PageProblem.SITE_ERROR, load("http://loop.example.com:$port/0").problem)
        assertEquals(6, requests.count { "robots" !in it })
    }

    @Test
    fun robotsTxtIsKeptForADay() {
        pages["jobs.example.com/1"] = { answer(200, page) }
        for ((lifetime, expected) in listOf(1.days to 1, Duration.ZERO to 3)) {
            requests.clear()
            loader(
                robotsLifetime = lifetime,
            ).use { runBlocking { repeat(3) { _ -> it.load("http://jobs.example.com:$port/1") } } }
            assertEquals(expected, requests.count { "robots" in it })
        }
    }

    @Test
    fun closedPortIsASiteError() {
        val loaded = load("http://jobs.example.com:1/1")
        assertEquals(PageProblem.SITE_ERROR, loaded.problem)
        assertContains(loaded.toString(), "jobs.example.com")
    }

    private fun load(link: String, timeLimit: Duration = 5.seconds): LoadedPage =
        loader(timeLimit).use { runBlocking { it.load(link) } }

    private fun loader(timeLimit: Duration = 5.seconds, robotsLifetime: Duration = 1.days) =
        PageLoader({ it == loopback }, dns, ports = null, timeLimit, robotsLifetime)

    private fun HttpExchange.answer(code: Int, body: String = "", vararg headers: Pair<String, String>) =
        answer(code, body.toByteArray(), *headers)

    private fun HttpExchange.answer(code: Int, body: ByteArray, vararg headers: Pair<String, String>) {
        responseHeaders.add("Content-Type", "text/html")
        headers.forEach { (name, value) -> responseHeaders.set(name, value) }
        sendResponseHeaders(code, if (body.isEmpty()) -1 else body.size.toLong())
        if (body.isNotEmpty()) responseBody.write(body)
    }
}
