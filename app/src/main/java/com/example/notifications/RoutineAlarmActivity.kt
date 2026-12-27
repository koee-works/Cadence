package com.example.notifications

import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibratorManager
import android.os.Vibrator
import android.os.VibrationEffect
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.example.CadenceApplication
import com.example.ui.theme.CadenceTheme
import com.example.ui.theme.LocalCadenceColors
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class RoutineAlarmActivity : ComponentActivity() {

    private var ringtone: Ringtone? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            )
        }

        val routineId = intent?.getLongExtra(NotificationHelper.EXTRA_ROUTINE_ID, -1L) ?: -1L
        val routineName = intent?.getStringExtra(NotificationHelper.EXTRA_ROUTINE_NAME) ?: "Routine Alarm"
        val alertBody = intent?.getStringExtra(NotificationHelper.EXTRA_ALERT_BODY) ?: "Time for your routine"
        val snoozeMinutes = intent?.getIntExtra(NotificationHelper.EXTRA_SNOOZE_MINUTES, 15) ?: 15
        val notificationId = intent?.getIntExtra(
            NotificationHelper.EXTRA_NOTIFICATION_ID,
            if (routineId > 0L) routineId.toInt() else NotificationHelper.TEST_NOTIFICATION_ID,
        ) ?: NotificationHelper.TEST_NOTIFICATION_ID
        val isTest = intent?.getBooleanExtra(NotificationHelper.EXTRA_IS_TEST, false) ?: false

        // Cancel the persistent notification loop and take over cleanly inside the alarm screen
        NotificationHelper.dismissNotification(this, notificationId)
        startAlarmRingtone()
        // Dismissing the notification stops its vibration too, so the screen vibrates itself.
        startAlarmVibration()

        val app = application as? CadenceApplication

        setContent {
            // Read as state, so the screen uses your theme once settings load (it used to read a
            // variable that changed after the screen was built, so the theme never applied).
            val themePref by remember(app) {
                app?.settingsDataStore?.settingsFlow?.map { it.themePreference }
                    ?: kotlinx.coroutines.flow.flowOf(ThemePreference.SYSTEM)
            }.collectAsState(initial = ThemePreference.SYSTEM)
            val animationStyle by remember(app) {
                app?.settingsDataStore?.settingsFlow?.map { it.animationStyle }
                    ?: kotlinx.coroutines.flow.flowOf(com.example.ui.theme.AnimationStyle.AUTO)
            }.collectAsState(initial = com.example.ui.theme.AnimationStyle.AUTO)
            CadenceTheme(themePreference = themePref, animationStyle = animationStyle) {
                RoutineAlarmScreen(
                    routineName = routineName,
                    alertBody = alertBody,
                    snoozeMinutes = snoozeMinutes,
                    isTest = isTest,
                    onLogNow = {
                        stopAlarmRingtone()
                        if (!isTest && routineId > 0L && app != null) {
                            lifecycleScope.launch {
                                app.repository.logRoutine(routineId)
                                finish()
                            }
                        } else {
                            finish()
                        }
                    },
                    onSnooze = {
                        stopAlarmRingtone()
                        if (!isTest && routineId > 0L && app != null) {
                            lifecycleScope.launch {
                                app.repository.snoozeRoutine(routineId, snoozeMinutes)
                                finish()
                            }
                        } else {
                            finish()
                        }
                    },
                    onDismiss = {
                        stopAlarmRingtone()
                        finish()
                    },
                )
            }
        }
    }

    private fun startAlarmRingtone() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: return
            val tone = RingtoneManager.getRingtone(this, uri) ?: return
            tone.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                tone.isLooping = true
            }
            tone.play()
            ringtone = tone
        } catch (_: Exception) {
            // Safe fallback if the device/emulator has no alarm ringtone audio output
        }
    }

    private fun stopAlarmRingtone() {
        try {
            ringtone?.stop()
        } catch (_: Exception) {
        }
        ringtone = null
        stopAlarmVibration()
    }

    private var vibrator: Vibrator? = null

    /** The alarm channel's pattern, repeating until the alarm is handled. */
    private fun startAlarmVibration() {
        val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        } ?: return
        if (!v.hasVibrator()) return
        val pattern = longArrayOf(0L, 600L, 350L, 600L, 350L, 600L, 1200L)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(pattern, 0)
            }
            vibrator = v
        } catch (_: Exception) {
        }
    }

    private fun stopAlarmVibration() {
        try {
            vibrator?.cancel()
        } catch (_: Exception) {
        }
        vibrator = null
    }

    override fun onDestroy() {
        stopAlarmRingtone()
        super.onDestroy()
    }
}

@Composable
private fun RoutineAlarmScreen(
    routineName: String,
    alertBody: String,
    snoozeMinutes: Int,
    isTest: Boolean,
    onLogNow: () -> Unit,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit,
) {
    val extended = LocalCadenceColors.current
    val motion = com.example.ui.theme.LocalCadenceMotion.current
    val pulseTransition = rememberInfiniteTransition(label = "alarm_pulse")
    val animatedPulse by pulseTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = motion.pulseMillis.coerceAtLeast(1)),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "alarm_ring_scale",
    )
    // With motion off the ring stays still; the sound and vibration still get attention.
    val pulseScale = if (motion.enabled) animatedPulse else 1f

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(extended.heroCardStart, extended.heroCardEnd),
                    ),
                )
                .padding(innerPadding)
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = extended.heroContent.copy(alpha = 0.16f),
                ) {
                    Text(
                        text = if (isTest) "Test Alarm Alert" else "Routine Alarm",
                        style = MaterialTheme.typography.labelLarge,
                        color = extended.heroContent,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }

                Box(
                    modifier = Modifier
                        .size(132.dp)
                        .scale(pulseScale),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        modifier = Modifier.size(132.dp),
                        shape = CircleShape,
                        color = extended.heroContent.copy(alpha = 0.16f),
                    ) {}
                    Surface(
                        modifier = Modifier.size(96.dp),
                        shape = CircleShape,
                        color = extended.heroRingAccent,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Alarm,
                                contentDescription = "Routine alarm",
                                tint = extended.heroCardStart,
                                modifier = Modifier.size(46.dp),
                            )
                        }
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = routineName,
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = extended.heroContent,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = alertBody,
                        style = MaterialTheme.typography.bodyLarge,
                        color = extended.heroContent.copy(alpha = 0.88f),
                        textAlign = TextAlign.Center,
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!isTest) {
                        Button(
                            onClick = onLogNow,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = extended.heroContent,
                                contentColor = extended.heroCardStart,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("alarm_log_now_button"),
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Log Now", style = MaterialTheme.typography.titleMedium)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            FilledTonalButton(
                                onClick = onSnooze,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("alarm_snooze_button"),
                            ) {
                                Icon(Icons.Rounded.Snooze, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Snooze ${snoozeMinutes}m")
                            }

                            OutlinedButton(
                                onClick = onDismiss,
                                shape = CircleShape,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = extended.heroContent,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("alarm_dismiss_button"),
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Dismiss")
                            }
                        }
                    } else {
                        Button(
                            onClick = onDismiss,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = extended.heroContent,
                                contentColor = extended.heroCardStart,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("alarm_dismiss_button"),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Dismiss Test Alarm", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }
}
