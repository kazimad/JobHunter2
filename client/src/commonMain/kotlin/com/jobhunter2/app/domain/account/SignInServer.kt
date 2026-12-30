package com.jobhunter2.app.domain.account

import com.jobhunter2.api.SignInNonce
import com.jobhunter2.api.SignedIn
import com.jobhunter2.app.domain.api.ApiFailure
import com.jobhunter2.app.domain.api.ApiResult

/** The part of the server that opens and closes a session (spec 005). */
interface SignInServer {
    suspend fun signInNonce(): ApiResult<SignInNonce>

    suspend fun signIn(idToken: String): ApiResult<SignedIn>

    /** [session] is not the one of the phone any more. */
    suspend fun signOut(session: String): ApiFailure?
}
