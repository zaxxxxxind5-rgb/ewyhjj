package com.example.android.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.core.database.ReminderEntity
import java.util.concurrent.TimeUnit

/**
 * Schedules and cancels local reminder notifications using AlarmManager.setAndAllowWhileIdle
 * (Play-policy compliant without requiring SCHEDULE_EXACT_ALARM / USE_EXACT_ALARM).
 */
class ReminderScheduler(private val context: Context) {

    fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Reminders & To-Do Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Scheduled reminders and recurring tasks created in ARMAN JARVIS."
                    enableVibration(true)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun schedule(reminder: ReminderEntity): Boolean {
        val triggerMs = reminder.dueAtMs ?: return false
        if (reminder.isCompleted || reminder.isCancelled || reminder.id <= 0L) return false
        ensureNotificationChannel()

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        val safeTrigger = triggerMs.coerceAtLeast(System.currentTimeMillis() + 5_000L)
        val pendingIntent = buildTriggerPendingIntent(reminder)

        return try {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                safeTrigger,
                pendingIntent
            )
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "Unable to schedule alarm for reminder ${reminder.id}", e)
            false
        } catch (e: Exception) {
            Log.w(TAG, "AlarmManager error for reminder ${reminder.id}", e)
            false
        }
    }

    fun cancel(reminderId: Long) {
        if (reminderId <= 0L) return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, ReminderBroadcastReceiver::class.java).apply {
            action = ReminderBroadcastReceiver.ACTION_TRIGGER
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCodeFor(reminderId),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            alarmManager.cancel(pi)
            pi.cancel()
        }
    }

    private fun buildTriggerPendingIntent(reminder: ReminderEntity): PendingIntent {
        val intent = Intent(context, ReminderBroadcastReceiver::class.java).apply {
            action = ReminderBroadcastReceiver.ACTION_TRIGGER
            putExtra(EXTRA_REMINDER_ID, reminder.id)
            putExtra(EXTRA_REMINDER_TITLE, reminder.title)
            putExtra(EXTRA_REMINDER_NOTES, reminder.notes)
            putExtra(EXTRA_REMINDER_RECURRENCE, reminder.recurrence)
            putExtra(EXTRA_REMINDER_PRIORITY, reminder.priority)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(reminder.id),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun rescheduleAllPending(
        reminders: List<ReminderEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        var count = 0
        for (reminder in reminders) {
            if (reminder.isCompleted || reminder.isCancelled || reminder.id <= 0L) continue
            val due = reminder.dueAtMs ?: continue
            val effectiveDue = if (due <= nowMs && reminder.recurrence != "NONE") {
                computeNextDueMs(due, reminder.recurrence, nowMs) ?: continue
            } else if (due < nowMs - 60_000L) {
                // Skip severely stale one-time reminders instead of blasting unexpected overdue popups
                continue
            } else {
                due
            }
            if (schedule(reminder.copy(dueAtMs = effectiveDue))) {
                count++
            }
        }
        return count
    }

    companion object {
        private const val TAG = "ReminderScheduler"
        const val CHANNEL_ID = "nyvora_reminders"
        const val EXTRA_REMINDER_ID = "extra_reminder_id"
        const val EXTRA_REMINDER_TITLE = "extra_reminder_title"
        const val EXTRA_REMINDER_NOTES = "extra_reminder_notes"
        const val EXTRA_REMINDER_RECURRENCE = "extra_reminder_recurrence"
        const val EXTRA_REMINDER_PRIORITY = "extra_reminder_priority"
        const val SNOOZE_DURATION_MS = 15 * 60 * 1000L
        const val ALARM_MODE_NOTE =
            "Uses Play-compliant inexact AlarmManager.setAndAllowWhileIdle; Android 15 / Xiaomi HyperOS may defer delivery in Doze or Battery Saver."

        fun requestCodeFor(reminderId: Long): Int = (reminderId and 0x7FFF_FFFFL).toInt()

        /**
         * Computes the next due timestamp for recurring reminders (`DAILY` or `WEEKLY`)
         * using Calendar wall-clock arithmetic so DST transitions do not shift the reminder hour.
         * Returns null for one-time reminders (`NONE`).
         */
        fun computeNextDueMs(
            currentDueMs: Long,
            recurrence: String,
            nowMs: Long = System.currentTimeMillis()
        ): Long? {
            val field: Int
            val amount: Int
            when (recurrence.uppercase()) {
                "DAILY" -> {
                    field = java.util.Calendar.DAY_OF_YEAR
                    amount = 1
                }
                "WEEKLY" -> {
                    field = java.util.Calendar.WEEK_OF_YEAR
                    amount = 1
                }
                else -> return null
            }
            val cal = java.util.Calendar.getInstance().apply { timeInMillis = currentDueMs }
            var guard = 0
            do {
                cal.add(field, amount)
                guard++
            } while (cal.timeInMillis <= nowMs && guard < 1000)
            return cal.timeInMillis
        }
    }
}
