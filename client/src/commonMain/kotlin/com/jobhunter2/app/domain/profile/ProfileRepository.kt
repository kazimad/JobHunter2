package com.jobhunter2.app.domain.profile

import com.jobhunter2.analysis.Criteria
import com.jobhunter2.api.Profile
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.api.ApiResult

/** The criteria and the CV. They are only on the server, the phone keeps no copy (ADR-024). */
interface ProfileRepository {
    /** Null when the user has not saved anything yet. */
    suspend fun profile(): ApiResult<Profile?>

    suspend fun saveCriteria(criteria: Criteria): ApiResult<Profile>

    /** Null deletes the CV. */
    suspend fun saveCv(text: String?): ApiResult<Profile>

    /** Everything about the user leaves the server. Null means that it is done. */
    suspend fun deleteEverything(): ApiFailure?
}
