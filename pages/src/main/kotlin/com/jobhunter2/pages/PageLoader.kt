package com.jobhunter2.pages

import com.jobhunter2.api.PageProblem
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** The program names itself and does not look like a browser (spec 002, FR-5). */
private const val PRODUCT = "vacancy-reader"
private const val USER_AGENT = "$PRODUCT/0.1"

private const val MAX_REDIRECTS = 5
private const val MAX_LINK_LENGTH = 2_000
private const val MAX_PAGE_BYTES = 5_000_000L

/** RFC 9309 asks to read at least this much and lets us ignore the rest. */
private const val MAX_ROBOTS_BYTES = 512_000L
private const val MAX_CACHED_SITES = 1_000

private val REDIRECTS = setOf(301, 302, 303, 307, 308)

/** What came from one link, and what the journal needs (FR-16). Exactly one of [text] and [problem] is set. */
data class LoadedPage(
    val text: String?,
    val problem: PageProblem?,
    /** Only the name of the last site: the rest of a link may hold personal marks. */
    val site: String?,
    /** The page after unpacking, without `robots.txt`. */
    val sizeBytes: Long,
    val durationMs: Long,
)

/**
 * Loads one page that a user asked for (spec 002, FR-4…FR-8, FR-19): no cookies, no scripts, no second attempt.
 * The link can come from a stranger, so only public addresses are opened (ADR-013).
 */
class PageLoader internal constructor(
    isAllowed: (InetAddress) -> Boolean,
    dns: Dns,
    /** Null means any port. */
    private val ports: Set<Int>?,
    private val timeLimit: Duration = 15.seconds,
    private val robotsLifetime: Duration = 1.days,
) : AutoCloseable {
    constructor() : this(InetAddress::isPublic, Dns.SYSTEM, ports = setOf(80, 443))

    private val client =
        OkHttpClient
            .Builder()
            .socketFactory(GuardedSocketFactory(isAllowed))
            .dns(dns)
            // A proxy from the system settings would hide the real address from the check.
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            // OkHttp itself repeats a request after `503` with `Retry-After: 0`.
            .addNetworkInterceptor {
                it
                    .proceed(it.request())
                    .newBuilder()
                    .removeHeader("Retry-After")
                    .build()
            }.build()

    private val robots = ConcurrentHashMap<String, CachedRules>()

    suspend fun load(link: String): LoadedPage {
        val visit = Visit()
        val started = TimeSource.Monotonic.markNow()
        var text: String? = null
        var problem: PageProblem? = null
        try {
            val page = withTimeoutOrNull(timeLimit) { visit.open(link) }
            if (page == null) problem = PageProblem.SITE_ERROR else text = page.toText()
        } catch (e: PageException) {
            problem = e.problem
        } catch (e: IOException) {
            problem = e.toProblem()
        }
        return LoadedPage(text, problem, visit.site, visit.sizeBytes, started.elapsedNow().inWholeMilliseconds)
    }

    override fun close() {
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    private inner class Visit {
        var site: String? = null
            private set
        var sizeBytes = 0L
            private set

        suspend fun open(link: String): Answer {
            var url =
                link.takeIf { it.length <= MAX_LINK_LENGTH }?.toHttpUrlOrNull()
                    ?: throw PageException(PageProblem.BAD_LINK)
            repeat(MAX_REDIRECTS + 1) {
                url.requireAllowed()
                site = url.host
                if (!rulesOf(url).allows(url.pathAndQuery)) throw PageException(PageProblem.FORBIDDEN_BY_SITE)
                val answer = get(url, MAX_PAGE_BYTES)
                sizeBytes = answer.body.size.toLong()
                url = answer.redirect ?: return answer.also { it.requirePage() }
            }
            throw PageException(PageProblem.SITE_ERROR)
        }
    }

    private suspend fun rulesOf(url: HttpUrl): RobotsRules {
        val origin = "${url.scheme}://${url.host}:${url.port}"
        robots[origin]?.takeIf { it.loadedAt.elapsedNow() < robotsLifetime }?.let { return it.rules }
        val rules = loadRules(url)
        if (robots.size >= MAX_CACHED_SITES) robots.clear()
        robots[origin] = CachedRules(rules, TimeSource.Monotonic.markNow())
        return rules
    }

    private suspend fun loadRules(site: HttpUrl): RobotsRules {
        var url = site.resolve("/robots.txt")!!
        repeat(MAX_REDIRECTS + 1) {
            url.requireAllowed()
            val answer = get(url, MAX_ROBOTS_BYTES)
            url = answer.redirect ?: return when (answer.code) {
                in 200..299 -> RobotsRules.parse(answer.body.decodeToString(), PRODUCT)
                in 400..499 -> RobotsRules.ALLOW_ALL
                else -> throw PageException(PageProblem.SITE_ERROR)
            }
        }
        throw PageException(PageProblem.SITE_ERROR)
    }

    /** Ports and logins. The address itself is checked by [GuardedSocketFactory]. */
    private fun HttpUrl.requireAllowed() {
        val isAllowed = username.isEmpty() && password.isEmpty() && (ports == null || port in ports)
        if (!isAllowed) throw PageException(PageProblem.BAD_LINK)
    }

    private suspend fun get(url: HttpUrl, maxBytes: Long): Answer =
        suspendCancellableCoroutine { continuation ->
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "text/html, application/xhtml+xml, text/plain;q=0.9")
                    .build()
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

                    override fun onResponse(call: Call, response: Response) {
                        // Anything thrown here would be lost in a thread of OkHttp.
                        val answer =
                            runCatching {
                                response.use { body ->
                                    // Without this OkHttp reads the rest for a while to keep the connection.
                                    body.read(maxBytes).also { if (it.isCut) call.cancel() }
                                }
                            }
                        answer.fold(continuation::resume, continuation::resumeWithException)
                    }
                },
            )
        }

    private class CachedRules(
        val rules: RobotsRules,
        val loadedAt: TimeSource.Monotonic.ValueTimeMark,
    )
}

private class PageException(
    val problem: PageProblem,
) : Exception()

private class Answer(
    val url: HttpUrl,
    val code: Int,
    val redirect: HttpUrl?,
    val isBotCheck: Boolean,
    val type: MediaType?,
    val body: ByteArray,
    val isCut: Boolean,
) {
    /** Workable gives Markdown to programs. */
    private val isPlainText get() = type?.type == "text" && type.subtype in setOf("plain", "markdown")
    private val isHtml get() = type == null || type.subtype == "html" || type.subtype == "xhtml+xml"

    fun requirePage() {
        val problem =
            when {
                isBotCheck || code in setOf(401, 403, 429) -> PageProblem.BLOCKED
                code == 404 || code == 410 -> PageProblem.NOT_FOUND
                code !in 200..299 -> PageProblem.SITE_ERROR
                !isPlainText && !isHtml -> PageProblem.UNSUPPORTED_CONTENT
                isCut -> PageProblem.TOO_LARGE
                else -> return
            }
        throw PageException(problem)
    }

    fun toText(): String {
        val charset = type?.charset()
        return if (isPlainText) {
            body
                .toString(
                    charset ?: Charsets.UTF_8,
                ).trim()
        } else {
            htmlToText(body, charset?.name(), url.toString())
        }
    }
}

private fun Response.read(maxBytes: Long): Answer {
    val redirect =
        if (code in REDIRECTS) {
            val target = header("Location") ?: throw PageException(PageProblem.SITE_ERROR)
            // Null for `file:`, `ftp:` and everything else that is not http.
            request.url.resolve(target) ?: throw PageException(PageProblem.BAD_LINK)
        } else {
            null
        }
    val source = body!!.source()
    // The size is counted after unpacking: a small archive can hold gigabytes.
    val isCut = isSuccessful && source.request(maxBytes + 1)
    return Answer(
        url = request.url,
        code = code,
        redirect = redirect,
        // Cloudflare marks its check for bots this way.
        isBotCheck = header("cf-mitigated") == "challenge",
        type = body!!.contentType(),
        body = if (isSuccessful) source.buffer.readByteArray(minOf(source.buffer.size, maxBytes)) else ByteArray(0),
        isCut = isCut,
    )
}

private val HttpUrl.pathAndQuery: String get() = encodedPath + encodedQuery?.let { "?$it" }.orEmpty()

/** A host can have several addresses, then OkHttp keeps earlier failures as suppressed ones. */
private fun Throwable.toProblem(): PageProblem {
    val all = generateSequence(this) { it.cause }.take(5).flatMap { listOf(it) + it.suppressed }
    val isBadLink = all.any { it is ForbiddenAddressException || it is UnknownHostException }
    return if (isBadLink) PageProblem.BAD_LINK else PageProblem.SITE_ERROR
}
