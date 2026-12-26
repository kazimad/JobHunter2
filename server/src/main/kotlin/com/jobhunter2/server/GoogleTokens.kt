package com.jobhunter2.server

import com.nimbusds.jose.JOSEException
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.KeySourceException
import com.nimbusds.jose.jwk.source.JWKSource
import com.nimbusds.jose.jwk.source.JWKSourceBuilder
import com.nimbusds.jose.proc.BadJOSEException
import com.nimbusds.jose.proc.JWSVerificationKeySelector
import com.nimbusds.jose.proc.SecurityContext
import com.nimbusds.jose.util.DefaultResourceRetriever
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.proc.DefaultJWTClaimsVerifier
import com.nimbusds.jwt.proc.DefaultJWTProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import java.text.ParseException
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/** Who Google says it is. The address lives only as long as the request (spec 005, FR-6). Not a data class, so nothing prints it. */
class GooglePerson(
    /** The permanent number of the person in Google. */
    val sub: String,
    /** Null when Google has not confirmed that the address belongs to the person. */
    val confirmedEmail: String?,
    val nonce: String?,
)

/** The keys of Google cannot be loaded, so nobody can be checked now. */
class GoogleUnavailableException : Exception()

/** Checks ID tokens of Google: the signature, who made it, for which app and until when (spec 005, FR-2, ADR-031). */
class GoogleTokens(
    clientId: String,
    keys: JWKSource<SecurityContext> = googleKeys(),
) {
    private val processor =
        DefaultJWTProcessor<SecurityContext>().apply {
            // The list of algorithms is ours. The token must not choose how it is checked.
            jwsKeySelector = JWSVerificationKeySelector(JWSAlgorithm.RS256, keys)
            jwtClaimsSetVerifier =
                DefaultJWTClaimsVerifier(clientId, JWTClaimsSet.Builder().build(), setOf("sub", "iss", "iat", "exp"))
        }

    /** Null for a token that Google did not give, or gave to another app, or that is out of date. */
    suspend fun read(idToken: String): GooglePerson? =
        withContext(Dispatchers.IO) {
            try {
                processor.process(idToken, null).takeIf { it.issuer in ISSUERS }?.toPerson()
            } catch (_: ParseException) {
                null
            } catch (_: BadJOSEException) {
                null
            } catch (_: KeySourceException) {
                throw GoogleUnavailableException()
            } catch (_: JOSEException) {
                null
            }
        }

    private fun JWTClaimsSet.toPerson(): GooglePerson? {
        val number = subject?.ifEmpty { null } ?: return null
        val isConfirmed = getClaim("email_verified")?.toString() == "true"
        return GooglePerson(
            sub = number,
            confirmedEmail = (getClaim("email") as? String)?.takeIf { isConfirmed },
            nonce = getClaim("nonce") as? String,
        )
    }

    internal companion object {
        /** https://developers.google.com/identity/gsi/web/guides/verify-google-id-token */
        private val ISSUERS = setOf("https://accounts.google.com", "accounts.google.com")
        private const val KEYS_URL = "https://www.googleapis.com/oauth2/v3/certs"
        private const val TIMEOUT_MS = 5_000
        private const val MAX_KEYS_BYTES = 50 * 1024

        /**
         * Google changes its keys every few days. A token with an unknown key loads them at once. The library has a limit for that, but it
         * takes no network for a wrong token. The limit of the sign-in (NFR-1) is enough.
         */
        fun googleKeys(url: String = KEYS_URL): JWKSource<SecurityContext> =
            JWKSourceBuilder
                .create<SecurityContext>(
                    URI(url).toURL(),
                    DefaultResourceRetriever(TIMEOUT_MS, TIMEOUT_MS, MAX_KEYS_BYTES),
                ).cache(1.hours.inWholeMilliseconds, 15.seconds.inWholeMilliseconds)
                .rateLimited(false)
                .retrying(true)
                .build()
    }
}
