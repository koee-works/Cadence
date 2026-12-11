package com.example.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.entity.AlertQuality

object NotificationHelper {

    const val CHANNEL_SILENT = "cadence_reminders_silent"
    const val CHANNEL_REMINDERS = "cadence_reminders"
    const val CHANNEL_ALARMS = "cadence_alarms"

    const val TEST_NOTIFICATION_ID = 9999

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return

            val silentChannel = NotificationChannel(
                CHANNEL_SILENT,
                context.getString(R.string.notification_channel_silent_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.notification_channel_silent_desc)
                setSound(null, null)
                enableVibration(false)
            }

            val standardChannel = NotificationChannel(
                CHANNEL_REMINDERS,
                context.getString(R.string.notification_channel_reminders_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.notification_channel_reminders_desc)
                enableVibration(true)
            }

            val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val alarmAudioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val alarmChannel = NotificationChannel(
                CHANNEL_ALARMS,
                context.getString(R.string.notification_channel_alarms_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.notification_channel_alarms_desc)
                setSound(alarmUri, alarmAudioAttributes)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 600L, 350L, 600L, 350L, 600L)
                setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }

            manager.createNotificationChannels(listOf(silentChannel, standardChannel, alarmChannel))
        }
    }

    fun channelIdForQuality(alertQuality: AlertQuality): String = when (alertQuality) {
        AlertQuality.SILENT_NOTIFICATION -> CHANNEL_SILENT
        AlertQuality.STANDARD_NOTIFICATION -> CHANNEL_REMINDERS
        AlertQuality.ALARM -> CHANNEL_ALARMS
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = context.getSystemService(AlarmManager::class.java)
            alarmManager?.canScheduleExactAlarms() == true
        } else {
            true
        }
    }

    fun canUseFullScreenIntent(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.canUseFullScreenIntent() == true
        } else {
            true
        }
    }

    fun openExactAlarmSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.fromParts("package", context.packageName, null),
            )
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            )
        }
        launchSettingsSafely(context, intent)
    }

    fun openFullScreenIntentSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Intent(
                Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                Uri.fromParts("package", context.packageName, null),
            )
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        }
        launchSettingsSafely(context, intent)
    }

    fun openNotificationSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            )
        }
        launchSettingsSafely(context, intent)
    }

    private fun launchSettingsSafely(context: Context, primaryIntent: Intent) {
        try {
            context.startActivity(primaryIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            val fallback = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(fallback)
            } catch (_: ActivityNotFoundException) {
            }
        }
    }

    fun showRoutineReminder(
        context: Context,
        routineId: Long,
        routineName: String,
        bodyText: String,
        snoozeMinutes: Int,
        alertQuality: AlertQuality = AlertQuality.STANDARD_NOTIFICATION,
        isTest: Boolean = false,
    ) {
        ensureChannels(context)
        if (!hasNotificationPermission(context)) return

        val notificationId = if (isTest) TEST_NOTIFICATION_ID else routineId.toInt()
        val channelId = channelIdForQuality(alertQuality)

        val logIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_LOG_FROM_NOTIFICATION
            putExtra(EXTRA_ROUTINE_ID, routineId)
        }
        val logPendingIntent = PendingIntent.getBroadcast(
            context,
            (notificationId * 10 + 1),
            logIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val snoozeIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_SNOOZE_FROM_NOTIFICATION
            putExtra(EXTRA_ROUTINE_ID, routineId)
            putExtra(EXTRA_SNOOZE_MINUTES, snoozeMinutes)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            (notificationId * 10 + 2),
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val dismissIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_DISMISS_ALARM
            putExtra(EXTRA_ROUTINE_ID, routineId)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            context,
            (notificationId * 10 + 3),
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val contentPendingIntent = if (alertQuality == AlertQuality.ALARM) {
            val alarmIntent = Intent(context, RoutineAlarmActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_ROUTINE_ID, routineId)
                putExtra(EXTRA_ROUTINE_NAME, routineName)
                putExtra(EXTRA_ALERT_BODY, bodyText)
                putExtra(EXTRA_SNOOZE_MINUTES, snoozeMinutes)
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
                putExtra(EXTRA_IS_TEST, isTest)
            }
            PendingIntent.getActivity(
                context,
                notificationId * 10 + 4,
                alarmIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        } else {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (!isTest) putExtra(EXTRA_ROUTINE_ID, routineId)
            }
            PendingIntent.getActivity(
                context,
                notificationId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_swirl)
            .setContentTitle(
                if (alertQuality == AlertQuality.ALARM) "Alarm: $routineName" else routineName,
            )
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setContentIntent(contentPendingIntent)

        when (alertQuality) {
            AlertQuality.SILENT_NOTIFICATION -> {
                builder
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setSilent(true)
                    .setAutoCancel(true)
                    .setCategory(NotificationCompat.CATEGORY_REMINDER)
            }
            AlertQuality.STANDARD_NOTIFICATION -> {
                builder
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true)
                    .setCategory(NotificationCompat.CATEGORY_REMINDER)
            }
            AlertQuality.ALARM -> {
                val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                builder
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setSound(alarmUri, AudioManager.STREAM_ALARM)
                    .setOngoing(true)
                    .setAutoCancel(false)
                    .setFullScreenIntent(contentPendingIntent, true)
            }
        }

        if (!isTest) {
            builder
                .addAction(0, context.getString(R.string.action_log_now), logPendingIntent)
                .addAction(0, "Snooze ${snoozeMinutes}m", snoozePendingIntent)
        }

        if (alertQuality == AlertQuality.ALARM) {
            builder.addAction(0, context.getString(R.string.action_dismiss), dismissPendingIntent)
        }

        val notification = builder.build()
        if (alertQuality == AlertQuality.ALARM) {
            notification.flags = notification.flags or Notification.FLAG_INSISTENT
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            try {
                NotificationManagerCompat.from(context).notify(notificationId, notification)
            } catch (_: SecurityException) {
                // Permission was revoked between check and dispatch
            }
        }
    }

    fun showTestAlert(
        context: Context,
        alertQuality: AlertQuality = AlertQuality.STANDARD_NOTIFICATION,
    ) {
        val (title, body) = when (alertQuality) {
            AlertQuality.SILENT_NOTIFICATION ->
                "Silent Notification Test" to "Quiet banner in your shade—no sound or vibration."
            AlertQuality.STANDARD_NOTIFICATION ->
                "Standard Notification Test" to "Standard reminder chime and vibration are working."
            AlertQuality.ALARM ->
                "Alarm Alert Test" to "Urgent looping alarm for critical routines. Tap Dismiss or open to stop."
        }
        showRoutineReminder(
            context = context,
            routineId = -1L,
            routineName = title,
            bodyText = body,
            snoozeMinutes = 10,
            alertQuality = alertQuality,
            isTest = true,
        )
    }

    fun showTestNotification(context: Context) {
        showTestAlert(context, AlertQuality.STANDARD_NOTIFICATION)
    }

    fun dismissNotification(context: Context, notificationId: Int) {
        NotificationManagerCompat.from(context).cancel(notificationId)
    }

    fun dismissNotification(context: Context, routineId: Long) {
        NotificationManagerCompat.from(context).cancel(routineId.toInt())
    }

    const val EXTRA_ROUTINE_ID = "extra_routine_id"
    const val EXTRA_ROUTINE_NAME = "extra_routine_name"
    const val EXTRA_ALERT_BODY = "extra_alert_body"
    const val EXTRA_SNOOZE_MINUTES = "extra_snooze_minutes"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    const val EXTRA_IS_TEST = "extra_is_test"
}
