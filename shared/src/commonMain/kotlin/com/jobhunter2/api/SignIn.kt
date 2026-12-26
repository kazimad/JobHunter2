package com.jobhunter2.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// These are not data classes: their `toString` would print secrets (spec 005, NFR-2).

/** The answer of `POST /sign-in/nonce`. Google puts [nonce] into its token, and the server takes it only once. */
@Serializable
class SignInNonce(
    val nonce: String,
)

/** The body of `POST /sign-in`: what Google gave to the app. */
@Serializable
class SignInRequest(
    @SerialName("id_token") val idToken: String,
)

/** The answer of `POST /sign-in`. Every other request carries [session] in the header `Authorization: Bearer`. */
@Serializable
class SignedIn(
    val session: String,
    /** The number of the person on our server. It says nothing about Google. */
    @SerialName("account_id") val accountId: String,
)
