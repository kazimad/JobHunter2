package com.jobhunter2.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.jobhunter2.app.presentation.navigation.AppNavigation
import com.jobhunter2.app.presentation.theme.JobHunterTheme
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

class MainActivity : ComponentActivity() {
    /** Notifications that the user has opened. The screens take them when they are ready. */
    private val notices = Channel<OpenedNotice>(Channel.CONFLATED)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // A new activity after a rotation still has its first intent.
        if (savedInstanceState == null) take(intent)
        setContent {
            JobHunterTheme { AppNavigation(application as JobHunterApp, notices.receiveAsFlow()) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    private fun take(intent: Intent) {
        // The recent apps start the app with its last intent. The user does not open the old notification again.
        val isOld = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (intent.action == ACTION_STEPS && !isOld) notices.trySend(OpenedNotice(intent.getStringExtra(VACANCY_ID)))
    }

    companion object {
        private const val ACTION_STEPS = "com.jobhunter2.app.STEPS"
        private const val VACANCY_ID = "vacancy_id"

        /** Opens one application, or the list when [vacancyId] is null. An app that is open already keeps its screens. */
        fun openSteps(context: Context, vacancyId: String?): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_STEPS)
                .putExtra(VACANCY_ID, vacancyId)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
    }
}

/** Null when the notification was about several applications. */
class OpenedNotice(
    val vacancyId: String?,
)
