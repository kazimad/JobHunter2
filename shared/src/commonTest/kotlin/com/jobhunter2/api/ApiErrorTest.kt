package com.jobhunter2.api

import com.jobhunter2.analysis.Importance
import com.jobhunter2.analysis.MatchAnswer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class ApiErrorTest {
    private val appJson =
        Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

    @Test
    fun ac30_oldAppReadsAnUnknownCode() {
        val answer = """{"code": "added_next_year", "request_id": "r1", "hint": "new field"}"""
        assertEquals(ApiError(code = null, requestId = "r1"), appJson.decodeFromString(answer))
    }

    /** An installed app knows these words. A new one is fine, a renamed or a lost one breaks the app. */
    @Test
    fun wordsOfTheApiAreNotRenamed() {
        assertEquals(
            "bad_request unauthorized not_invited not_found method_not_allowed unsupported_media_type " +
                "text_too_short text_too_long limit_reached too_many_requests no_cv not_analyzed internal_error unavailable",
            codes<ErrorCode>(),
        )
        assertEquals(
            "blocked forbidden_by_site not_found site_error bad_link unsupported_content too_large no_text",
            codes<PageProblem>(),
        )
        assertEquals(
            "processing done not_a_vacancy unsupported_language page_unavailable failed",
            codes<VacancyStatus>(),
        )
        assertEquals("not_started processing done failed", codes<MatchStatus>())
        assertEquals("no_cv stop_factor no_criteria limit_reached not_requested", codes<NoMatchReason>())
        assertEquals("missing partial have", codes<MatchAnswer>())
        assertEquals("must nice", codes<Importance>())
    }

    /** The app shows such a comparison as one that nobody has asked for (spec 006, section 6). */
    @Test
    fun oldAppReadsAnUnknownReasonOfNoComparison() {
        val answer = """{"status": "not_started", "reason": "added_next_year"}"""
        assertEquals(CvMatch(MatchStatus.NOT_STARTED), appJson.decodeFromString(answer))
    }

    private inline fun <reified T : Enum<T>> codes() =
        enumValues<T>().joinToString(" ") { Json.encodeToString(it).trim('"') }
}
