package com.example.android.reminders

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.domain.agent.NyvoraAgentContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Handles triggered reminder alarms, Complete action, and Snooze (+15 min) action.
 */
class ReminderBroadcastReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getLongExtra(ReminderScheduler.EXTRA_REMINDER_ID, -1L)
        if (reminderId <= 0L) return

        val appContext = context.applicationContext
        val container = NyvoraAgentContainer.getInstance(appContext)
        val notificationManager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ACTION_COMPLETE -> {
                        val existing = container.personalRepository.getReminderById(reminderId)
                        val now = System.currentTimeMillis()
                        if (existing != null && existing.recurrence != "NONE") {
                            // Only advance if dueAtMs is not already scheduled in the future
                            // (ACTION_TRIGGER already advances recurring alarms when fired).
                            val existingDue = existing.dueAtMs ?: now
                            if (existingDue <= now + 5_000L) {
                                val nextDue = ReminderScheduler.computeNextDueMs(
                                    currentDueMs = existingDue,
                                    recurrence = existing.recurrence,
                                    nowMs = now
                                )
                                if (nextDue != null) {
                                    val updated = container.personalRepository.updateReminderDueAt(reminderId, nextDue)
                                    if (updated != null) container.reminderScheduler.schedule(updated)
                                }
                            }
                        } else {
                            container.personalRepository.setReminderCompleted(reminderId, true)
                            container.reminderScheduler.cancel(reminderId)
                        }
                        notificationManager?.cancel(notificationIdFor(reminderId))
                    }

                    ACTION_SNOOZE_15M -> {
                        val snoozeUntil = System.currentTimeMillis() + ReminderScheduler.SNOOZE_DURATION_MS
                        val updated = container.personalRepository.snoozeReminder(reminderId, snoozeUntil)
                        if (updated != null) {
                            container.reminderScheduler.schedule(updated)
                        }
                        notificationManager?.cancel(notificationIdFor(reminderId))
                    }

                    ACTION_TRIGGER -> {
                        val record = container.personalRepository.getReminderById(reminderId)
                        if (record != null && !record.isCompleted && !record.isCancelled) {
                            postReminderNotification(
                                context = appContext,
                                reminderId = reminderId,
                                title = record.title,
                                notes = record.notes,
                                priority = record.priority
                            )
                            // Schedule next occurrence automatically for recurring reminders so none are missed
                            if (record.recurrence != "NONE") {
                                val nextDue = ReminderScheduler.computeNextDueMs(
                                    currentDueMs = record.dueAtMs ?: System.currentTimeMillis(),
                                    recurrence = record.recurrence
                                )
                                if (nextDue != null) {
                                    val updated = container.personalRepository.updateReminderDueAt(reminderId, nextDue)
                                    if (updated != null) {
                                        container.reminderScheduler.schedule(updated)
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("ReminderReceiver", "Error handling action=${intent.action} for reminder=$reminderId", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun postReminderNotification(
        context: Context,
        reminderId: Long,
        title: String,
        notes: String,
        priority: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val scheduler = ReminderScheduler(context)
        scheduler.ensureNotificationChannel()

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context,
            actionRequestCode(reminderId, 0),
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val completeIntent = Intent(context, ReminderBroadcastReceiver::class.java).apply {
            action = ACTION_COMPLETE
            putExtra(ReminderScheduler.EXTRA_REMINDER_ID, reminderId)
        }
        val completePending = PendingIntent.getBroadcast(
            context,
            actionRequestCode(reminderId, 1),
            completeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, ReminderBroadcastReceiver::class.java).apply {
            action = ACTION_SNOOZE_15M
            putExtra(ReminderScheduler.EXTRA_REMINDER_ID, reminderId)
        }
        val snoozePending = PendingIntent.getBroadcast(
            context,
            actionRequestCode(reminderId, 2),
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notifPriority = when (priority.uppercase()) {
            "HIGH" -> NotificationCompat.PRIORITY_HIGH
            "LOW" -> NotificationCompat.PRIORITY_LOW
            else -> NotificationCompat.PRIORITY_DEFAULT
        }

        val notification = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_nyvora)
            .setContentTitle(title)
            .setContentText(notes.ifBlank { "Scheduled reminder from ARMAN JARVIS" })
            .setStyle(NotificationCompat.BigTextStyle().bigText(notes.ifBlank { title }))
            .setPriority(notifPriority)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .addAction(0, "Complete", completePending)
            .addAction(0, "Snooze 15m", snoozePending)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.notify(notificationIdFor(reminderId), notification)
    }

    companion object {
        const val ACTION_TRIGGER = "com.arman.nyvora.action.REMINDER_TRIGGER"
        const val ACTION_COMPLETE = "com.arman.nyvora.action.REMINDER_COMPLETE"
        const val ACTION_SNOOZE_15M = "com.arman.nyvora.action.REMINDER_SNOOZE_15M"

        fun notificationIdFor(reminderId: Long): Int = 40000 + (reminderId.toInt() and 0x7FFF)

        fun actionRequestCode(reminderId: Long, actionSlot: Int): Int =
            (((reminderId and 0x0FFF_FFFFL).toInt()) * 4 + (actionSlot and 0x3)) and 0x7FFF_FFFF
    }
}
