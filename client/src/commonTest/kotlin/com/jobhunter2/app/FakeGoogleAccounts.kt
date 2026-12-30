package com.jobhunter2.app

import com.jobhunter2.app.domain.account.GoogleAccounts
import com.jobhunter2.app.domain.account.GoogleAnswer

/** The window of Google. The user chooses the account behind [answer]. */
class FakeGoogleAccounts(
    var answer: GoogleAnswer = GoogleAnswer.Token("token-of-google"),
) : GoogleAccounts {
    val nonces = mutableListOf<String>()
    var forgotten = 0

    override suspend fun ask(nonce: String): GoogleAnswer {
        nonces += nonce
        return answer
    }

    override suspend fun forget() {
        forgotten++
    }
}
