package com.jobhunter2.app.presentation.share

import android.app.ActivityManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.jobhunter2.app.JobHunterApp
import com.jobhunter2.app.MainActivity
import com.jobhunter2.app.presentation.navigation.AppScreens
import com.jobhunter2.app.presentation.navigation.Sending
import com.jobhunter2.app.presentation.navigation.rememberBackStack
import com.jobhunter2.app.presentation.share.screenFor
import com.jobhunter2.app.presentation.theme.JobHunterTheme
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
        if (savedInstanceState == null) closeOlderWindows()
        val app = application as JobHunterApp
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        val first = screenFor(text, key)
        if (savedInstanceState == null &&
            first is Sending &&
            text != null
        ) {
            app.graph.client.scope
                .launch {
                    app.graph.client.outbox
                        .add(text, key)
                }
        }
        setContent {
            JobHunterTheme { AppScreens(app, rememberBackStack(first), onExit = ::finish) }
        }
    }

    /** Every "Share" has a window of its own, see the manifest. One is enough: the vacancy of the older one is in the list. */
    private fun closeOlderWindows() {
        for (task in getSystemService(ActivityManager::class.java).appTasks) {
            try {
                val info = task.taskInfo ?: continue
                // Another app can be over the older window, for example the site of the vacancy. The person may want to go back to it.
                val isOurs = info.baseActivity == componentName && info.topActivity == componentName
                @Suppress("DEPRECATION") // The new name of the number needs Android 10.
                if (isOurs && info.id != taskId) task.finishAndRemoveTask()
            } catch (_: IllegalArgumentException) {
                // The window has just closed by itself.
            }
        }
    }

    /** Some apps ask the system to reuse the screen of the last "Share". A new text needs a new screen. */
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
