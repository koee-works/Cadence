package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.CadenceApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val routineId = intent.getLongExtra(NotificationHelper.EXTRA_ROUTINE_ID, -1L)
        if (routineId <= 0L && intent.action != ACTION_DISMISS_ALARM) return

        val app = context.applicationContext as? CadenceApplication ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ACTION_FIRE_REMINDER -> {
                        val settings = app.settingsDataStore.settingsFlow.first()
                        if (!settings.notificationsEnabled) return@launch
                        val routine = app.repository.getRoutineById(routineId) ?: return@launch
                        if (!routine.isActive || !routine.reminderEnabled) return@launch
                        val body = routine.customReminderText.ifBlank {
                            if (routine.notes.isNotBlank()) routine.notes
                            else "Time for ${routine.name}"
                        }
                        NotificationHelper.showRoutineReminder(
                            context = context,
                            routineId = routine.id,
                            routineName = routine.name,
                            bodyText = body,
                            snoozeMinutes = settings.defaultSnoozeMinutes,
                            alertQuality = routine.alertQuality,
                        )
                    }
                    ACTION_LOG_FROM_NOTIFICATION -> {
                        app.repository.logRoutine(routineId)
                        NotificationHelper.dismissNotification(context, routineId)
                    }
                    ACTION_SNOOZE_FROM_NOTIFICATION -> {
                        val snoozeMinutes = intent.getIntExtra(
                            NotificationHelper.EXTRA_SNOOZE_MINUTES,
                            15,
                        )
                        app.repository.snoozeRoutine(routineId, snoozeMinutes)
                        NotificationHelper.dismissNotification(context, routineId)
                    }
                    ACTION_DISMISS_ALARM -> {
                        val notificationId = intent.getIntExtra(
                            NotificationHelper.EXTRA_NOTIFICATION_ID,
                            if (routineId > 0L) routineId.toInt() else NotificationHelper.TEST_NOTIFICATION_ID,
                        )
                        NotificationHelper.dismissNotification(context, notificationId)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIRE_REMINDER = "com.example.ACTION_FIRE_REMINDER"
        const val ACTION_LOG_FROM_NOTIFICATION = "com.example.ACTION_LOG_FROM_NOTIFICATION"
        const val ACTION_SNOOZE_FROM_NOTIFICATION = "com.example.ACTION_SNOOZE_FROM_NOTIFICATION"
        const val ACTION_DISMISS_ALARM = "com.example.ACTION_DISMISS_ALARM"
    }
}
