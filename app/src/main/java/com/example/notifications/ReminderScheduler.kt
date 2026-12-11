package com.example.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.data.local.entity.AlertQuality
import com.example.data.local.entity.RoutineEntity
import com.example.data.preferences.UserSettings
import com.example.domain.engine.RoutineScheduleEngine

class ReminderScheduler(private val context: Context) {

    private val alarmManager: AlarmManager? =
        context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    fun scheduleForRoutine(routine: RoutineEntity, settings: UserSettings) {
        cancelForRoutine(routine.id)
        if (!settings.notificationsEnabled || !routine.isActive || !routine.reminderEnabled) {
            return
        }
        val dueAtMillis = routine.snoozedUntilMillis ?: routine.nextDueAtMillis ?: return
        val now = System.currentTimeMillis()
        val triggerMillis = RoutineScheduleEngine.computeReminderTriggerMillis(
            dueAtMillis = dueAtMillis,
            routineOffsetMinutes = routine.reminderOffsetMinutes,
            globalDefaultLeadMinutes = settings.defaultLeadMinutes,
            quietHoursEnabled = settings.quietHoursEnabled,
            quietStartMinutes = settings.quietStartMinutes,
            quietEndMinutes = settings.quietEndMinutes,
        )

        // Only fire alarms that are in the future or freshly triggered
        if (dueAtMillis < now - 60_000L) return
        val effectiveTrigger = maxOf(triggerMillis, now + 1_500L)

        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_FIRE_REMINDER
            putExtra(NotificationHelper.EXTRA_ROUTINE_ID, routine.id)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            routine.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val canUseExact = routine.alertQuality == AlertQuality.ALARM &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager?.canScheduleExactAlarms() == true)

        if (canUseExact) {
            try {
                alarmManager?.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    effectiveTrigger,
                    pendingIntent,
                )
                return
            } catch (_: SecurityException) {
                // Fall back to inexact allow-while-idle below
            }
        }

        alarmManager?.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            effectiveTrigger,
            pendingIntent,
        )
    }

    fun cancelForRoutine(routineId: Long) {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_FIRE_REMINDER
            putExtra(NotificationHelper.EXTRA_ROUTINE_ID, routineId)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            routineId.toInt(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pendingIntent != null) {
            alarmManager?.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }
}
