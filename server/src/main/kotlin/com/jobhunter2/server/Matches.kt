package com.jobhunter2.server

import com.jobhunter2.api.ErrorCode
import com.jobhunter2.server.db.MatchRequest
import com.jobhunter2.server.db.MatchStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post

/** Spec 006, section 6. The result is a part of `GET /vacancies/{id}`. */
fun Route.matches(store: MatchStore, runner: MatchRunner) =
    post("/vacancies/{id}/cv-match") {
        when (val answer = store.request(call.account, call.vacancyId())) {
            is MatchRequest.Accepted -> {
                answer.task?.let(runner::start)
                call.respond(HttpStatusCode.Accepted)
            }

            MatchRequest.NoCv -> throw ApiException(ErrorCode.NO_CV)

            MatchRequest.NotAnalyzed -> throw ApiException(ErrorCode.NOT_ANALYZED)

            MatchRequest.NoVacancy -> throw ApiException(ErrorCode.NOT_FOUND)
        }
    }
