package com.jobhunter2.app.presentation.reminders

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.flowWithLifecycle
import kotlinx.coroutines.flow.Flow

/**
 * Asks for the permission when the first date appears, and not at the start of the app: only then the user knows what it is for
 * (spec 003, FR-23). Before Android 13 there is nothing to ask for.
 */
@Composable
fun AskForNotifications(hasSteps: Flow<Boolean>, isAllowed: () -> Boolean) {
    val activity = LocalActivity.current
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || activity == null) return
    val permission = Manifest.permission.POST_NOTIFICATIONS
    // The answer needs no reaction: a reminder that is not allowed is just not visible.
    val request = rememberLauncherForActivityResult(RequestPermission()) {}
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(hasSteps, lifecycle) {
        var hadSteps: Boolean? = null
        // Another activity of the app can be on the screen, and two questions at once make no sense.
        hasSteps.flowWithLifecycle(lifecycle, Lifecycle.State.RESUMED).collect { hasNow ->
            val isFirst = hasNow && hadSteps == false
            hadSteps = hasNow
            // The system asks for a reason only after a refusal. One refusal is enough.
            val isRefused = activity.shouldShowRequestPermissionRationale(permission)
            if (isFirst && !isAllowed() && !isRefused) request.launch(permission)
        }
    }
}

/** The user can change it in the settings of the phone and come back. */
@Composable
fun isAllowedNow(isAllowed: () -> Boolean): Boolean {
    var isAllowedNow by remember { mutableStateOf(isAllowed()) }
    LifecycleResumeEffect(isAllowed) {
        isAllowedNow = isAllowed()
        onPauseOrDispose {}
    }
    return isAllowedNow
}

fun Context.openNotificationSettings() =
    startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
    )
