package com.jobhunter2.app.data.profile

import com.jobhunter2.analysis.Criteria
import com.jobhunter2.api.Change
import com.jobhunter2.api.Profile
import com.jobhunter2.api.ProfileUpdate
import com.jobhunter2.app.data.api.JobHunterApi
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.api.ApiResult
import com.jobhunter2.app.domain.profile.ProfileRepository
import dev.zacsweers.metro.Inject

/** The phone has answers of the server about the old profile. */
interface OldAnswers {
    /** No old verdict is visible after it (spec 004, FR-10). */
    suspend fun criteriaSaved()

    /** No answer about an old CV is on the phone after it (spec 006, FR-35). */
    suspend fun cvSaved()
}

@Inject
class ServerProfileRepository(
    private val api: JobHunterApi,
    private val answers: OldAnswers,
) : ProfileRepository {
    override suspend fun profile(): ApiResult<Profile?> = api.profile()

    override suspend fun saveCriteria(criteria: Criteria): ApiResult<Profile> =
        api.saveProfile(ProfileUpdate(criteria = criteria)).also { if (it is ApiResult.Ok) answers.criteriaSaved() }

    override suspend fun saveCv(text: String?): ApiResult<Profile> =
        api.saveProfile(ProfileUpdate(cv = Change.To(text))).also {
            // Without an answer nobody knows which CV the server has.
            if (it is ApiResult.Ok || it == ApiResult.Failed(ApiFailure.ServerSilent)) answers.cvSaved()
        }

    override suspend fun deleteEverything(): ApiFailure? = api.deleteEverything()
}
