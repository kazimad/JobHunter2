package com.jobhunter2.app

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.datastore.preferences.preferencesDataStore
import androidx.room3.Room
import com.jobhunter2.app.api.JobHunterApi
import com.jobhunter2.app.connection.EncryptedTokenStore
import com.jobhunter2.app.connection.KeystoreCipher
import com.jobhunter2.app.connection.TokenStore
import com.jobhunter2.app.outbox.AppDatabase
import com.jobhunter2.app.outbox.Outbox
import com.jobhunter2.app.outbox.OutboxWorker
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

private val Application.connectionStore by preferencesDataStore("connection")

/** Everything that lives as long as the app. There are few objects, so they are created by hand (ADR-018). */
class JobHunterApp : Application() {
    /** For work that must not stop together with a screen. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val tokens: TokenStore by lazy { EncryptedTokenStore(connectionStore, KeystoreCipher()) }
    val api: JobHunterApi by lazy { JobHunterApi(BuildConfig.SERVER_URL, tokens, OkHttp.create()) }
    private val database by lazy { Room.databaseBuilder<AppDatabase>(this, "app.db").build() }

    /** Grows when the criteria are saved: every open analysis has an old verdict then (spec 004, FR-10). */
    val criteriaVersion = MutableStateFlow(0)
    val outbox: Outbox by lazy {
        Outbox(database.outgoing(), api, scope, ::isOnline, schedule = { OutboxWorker.schedule(this) })
    }

    private fun isOnline(): Boolean {
        val networks = getSystemService(ConnectivityManager::class.java)
        val network = networks.getNetworkCapabilities(networks.activeNetwork)
        return network?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }
}
