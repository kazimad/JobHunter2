package com.jobhunter2.api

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
}
