package com.jobhunter2.server

import com.jobhunter2.server.db.AccountStore
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jose.jwk.source.ImmutableJWKSet
import com.nimbusds.jose.jwk.source.JWKSource
import com.nimbusds.jose.proc.SecurityContext
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import java.util.Date
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.toJavaInstant

/** Signs tokens as Google does, but with a key of its own. */
class FakeGoogle(
    private val accounts: AccountStore,
) {
    val keys: JWKSource<SecurityContext> = ImmutableJWKSet(JWKSet(KEY.toPublicJWK()))

    fun signIn(
        invited: List<String> = listOf(EMAIL),
        nonces: Nonces = Nonces(),
        keys: JWKSource<SecurityContext> = this.keys,
    ) = SignIn(GoogleTokens(CLIENT_ID, keys), Invited(invited), accounts, nonces)

    fun token(
        nonce: String?,
        sub: String = "google-1",
        email: String? = EMAIL,
        isConfirmed: Any? = true,
        audience: String = CLIENT_ID,
        issuer: String = "https://accounts.google.com",
        endsIn: Duration = 1.hours,
        key: RSAKey = KEY,
    ): String {
        val now = Clock.System.now()
        val claims =
            JWTClaimsSet
                .Builder()
                .issuer(issuer)
                .audience(audience)
                .subject(sub)
                .issueTime(Date.from((now + endsIn - 1.hours).toJavaInstant()))
                .expirationTime(Date.from((now + endsIn).toJavaInstant()))
                .claim("email", email)
                .claim("email_verified", isConfirmed)
                .claim("name", NAME)
                .claim("nonce", nonce)
                .build()
        val header = JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.keyID).build()
        return SignedJWT(header, claims).apply { sign(RSASSASigner(key)) }.serialize()
    }

    companion object {
        const val CLIENT_ID = "test.apps.googleusercontent.com"
        const val EMAIL = "name@example.com"
        const val NAME = "Test Person"
        private val KEY: RSAKey = newKey("key-1")

        fun newKey(id: String): RSAKey = RSAKeyGenerator(2048).keyID(id).generate()
    }
}
