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
import com.jobhunter2.app.outbox.Outbox
import com.jobhunter2.app.outbox.OutboxWorker
import com.jobhunter2.app.storage.AppDatabase
import com.jobhunter2.app.storage.ApplicationRepository
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

private val Application.connectionStore by preferencesDataStore("connection")

/** Everything that lives as long as the app. There are few objects, so they are created by hand (ADR-018). */
class JobHunterApp : Application() {
    /** For work that must not stop together with a screen. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val tokens: TokenStore by lazy { EncryptedTokenStore(connectionStore, KeystoreCipher()) }
    val api: JobHunterApi by lazy { JobHunterApi(BuildConfig.SERVER_URL, tokens, OkHttp.create()) }
    private val database by lazy { Room.databaseBuilder<AppDatabase>(this, "app.db").build() }
    val applications: ApplicationRepository by lazy {
        ApplicationRepository(database.applications(), api, scope, schedule = { OutboxWorker.schedule(this) })
    }
    val outbox: Outbox by lazy {
        Outbox(database.outgoing(), api, applications, scope, ::isOnline, schedule = { OutboxWorker.schedule(this) })
    }

    /** The app is open again, or there is a new token: a good moment for everything that waits. */
    fun resume() {
        applications.resume()
        outbox.resume()
    }

    fun isOnline(): Boolean {
        val networks = getSystemService(ConnectivityManager::class.java)
        val network = networks.getNetworkCapabilities(networks.activeNetwork)
        return network?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }
}
