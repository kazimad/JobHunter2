package com.jobhunter2.app.presentation.reminders

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Bundle
import com.jobhunter2.api.ApplicationSummary
import com.jobhunter2.app.MainActivity
import com.jobhunter2.app.R
import com.jobhunter2.app.domain.reminders.StepNotice
import com.jobhunter2.app.presentation.applications.title

/**
 * The real notification (spec 003, FR-20 and FR-24).
 *
 * A locked phone must not show the companies. A private notification with a public version is not enough: most phones show the private
 * text on the locked screen, until the user changes a setting. So a locked phone gets no companies at all, and what comes to an unlocked
 * one is secret: the locked screen does not have it.
 */
class StepNotification(
    private val context: Context,
    private val isLocked: () -> Boolean = context.getSystemService(KeyguardManager::class.java)::isDeviceLocked,
) : StepNotice {
    private val notifications = context.getSystemService(NotificationManager::class.java)

    /** False when the user has not allowed them or has turned them off in the settings of the phone. */
    val isAllowed: Boolean
        get() =
            notifications.areNotificationsEnabled() &&
                notifications.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    override fun show(steps: List<ApplicationSummary>) = post(steps, isQuiet = false)

    override fun keep(steps: List<ApplicationSummary>) {
        val shown =
            notifications.activeNotifications
                .find { it.id == ID }
                ?.notification
                ?.extras
                ?.getStringArray(STEPS) ?: return
        val left = steps.filter { it.id in shown }
        when {
            left.isEmpty() -> notifications.cancel(ID)
            left.size < shown.size -> post(left, isQuiet = true)
        }
    }

    private fun post(steps: List<ApplicationSummary>, isQuiet: Boolean) {
        notifications.createNotificationChannel(channel())
        val only = steps.singleOrNull()
        val notification =
            Notification
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_calendar)
                .setColor(context.getColor(R.color.icon_background))
                .setContentIntent(open(only?.id))
                .setAutoCancel(true)
                .setOnlyAlertOnce(isQuiet)
                .setCategory(Notification.CATEGORY_REMINDER)
                .addExtras(Bundle().apply { putStringArray(STEPS, steps.map { it.id }.toTypedArray()) })
        if (isLocked()) {
            notification
                .setContentTitle(context.getString(R.string.reminder_locked))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
        } else {
            val text = only?.let(::textOf) ?: steps.joinToString { it.name }
            notification
                .setContentTitle(only?.let(::titleOf) ?: titleOf(steps.size))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setVisibility(Notification.VISIBILITY_SECRET)
        }
        notifications.notify(ID, notification.build())
    }

    /** The user can turn it off or change its sound. A second call changes only the name, for a new language. */
    private fun channel() =
        NotificationChannel(
            CHANNEL,
            context.getString(R.string.reminder_channel),
            NotificationManager.IMPORTANCE_DEFAULT,
        )

    private fun titleOf(step: ApplicationSummary) =
        context.getString(R.string.reminder_title, context.getString(step.application.status.title), step.name)

    private fun titleOf(count: Int) = context.resources.getQuantityString(R.plurals.reminder_titles, count, count)

    /** The title of the vacancy is here only when the company is above it. */
    private fun textOf(step: ApplicationSummary): String {
        val title = step.vacancy.title
        if (step.vacancy.company == null || title == null) return context.getString(R.string.reminder_today)
        return context.getString(R.string.reminder_text, title)
    }

    private val ApplicationSummary.name
        get() = vacancy.company ?: vacancy.title ?: context.getString(R.string.analysis_no_title)

    private fun open(id: String?) =
        PendingIntent.getActivity(
            context,
            0,
            MainActivity.openSteps(context, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private companion object {
        const val CHANNEL = "steps"
        const val STEPS = "steps"
        const val ID = 1
    }
}
