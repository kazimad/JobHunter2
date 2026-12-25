package com.jobhunter2.app.share

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.navigation3.runtime.rememberNavBackStack
import com.jobhunter2.app.JobHunterApp
import com.jobhunter2.app.MainActivity
import com.jobhunter2.app.navigation.AppScreens
import com.jobhunter2.app.navigation.Sending
import com.jobhunter2.app.theme.JobHunterTheme
import kotlinx.coroutines.launch
import java.util.UUID

/** Takes what another app shares. There is no list under the first screen, so "Back" returns to that app (spec 002, FR-18). */
class ShareActivity : ComponentActivity() {
    private lateinit var key: String

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        key = savedInstanceState?.getString(KEY) ?: UUID.randomUUID().toString()
        // The system keeps the intent and can start the screen with it once more. It is not a new "Share".
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return
        }
        val app = application as JobHunterApp
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        val first = screenFor(text, key)
        if (savedInstanceState == null &&
            first is Sending &&
            text != null
        ) {
            app.scope.launch { app.outbox.add(text, key) }
        }
        setContent {
            JobHunterTheme { AppScreens(app, rememberNavBackStack(first), onExit = ::finish) }
        }
    }

    /** Some browsers ask the system to reuse the screen of the last "Share". A new text needs a new screen. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        startActivity(Intent(intent).setClass(this, ShareActivity::class.java).setFlags(0))
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY, key)
    }

    private companion object {
        const val KEY = "key"
    }
}
