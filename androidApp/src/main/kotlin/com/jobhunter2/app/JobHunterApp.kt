package com.jobhunter2.app

import android.app.Application
import androidx.datastore.preferences.preferencesDataStore
import com.jobhunter2.app.api.JobHunterApi
import com.jobhunter2.app.connection.EncryptedTokenStore
import com.jobhunter2.app.connection.KeystoreCipher
import com.jobhunter2.app.connection.TokenStore
import io.ktor.client.engine.okhttp.OkHttp

private val Application.connectionStore by preferencesDataStore("connection")

/** Everything that lives as long as the app. There are few objects, so they are created by hand (ADR-018). */
class JobHunterApp : Application() {
    val tokens: TokenStore by lazy { EncryptedTokenStore(connectionStore, KeystoreCipher()) }
    val api: JobHunterApi by lazy { JobHunterApi(BuildConfig.SERVER_URL, tokens, OkHttp.create()) }
}
