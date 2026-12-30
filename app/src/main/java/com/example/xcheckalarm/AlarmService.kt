package com.example.xcheckalarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class AlarmService : Service() {

    companion object {
        const val CHANNEL_ID = "xcheck_alarm_channel_v2"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START_ALARM = "com.example.xcheckalarm.ACTION_START_ALARM"
        const val ACTION_STOP_ALARM = "com.example.xcheckalarm.ACTION_STOP_ALARM"
        const val ACTION_ALARM_STATE_CHANGED = "com.example.xcheckalarm.ACTION_ALARM_STATE_CHANGED"

        const val EXTRA_ALARM_ID = "extra_alarm_id"
        const val EXTRA_LABEL = "extra_label"
        const val EXTRA_SNOOZE_SECONDS = "extra_snooze_seconds"
        const val EXTRA_SNOOZE_COUNT = "extra_snooze_count"
        const val EXTRA_IS_SNOOZE = "extra_is_snooze"
        const val EXTRA_IS_TEST = "extra_is_test"

        @Volatile
        private var mediaPlayer: MediaPlayer? = null

        @Volatile
        private var fallbackRingtone: Ringtone? = null

        @Volatile
        private var activeVibrator: Vibrator? = null

        @Volatile
        private var wakeLock: PowerManager.WakeLock? = null

        fun start(
            context: Context,
            alarmId: Int,
            label: String,
            snoozeSeconds: Int,
            snoozeCount: Int,
            isTest: Boolean
        ) {
            AlarmStore.setRingingState(context, alarmId, label, snoozeSeconds, snoozeCount, isTest)
            val serviceIntent = Intent(context, AlarmService::class.java).apply {
                action = ACTION_START_ALARM
                putExtra(EXTRA_ALARM_ID, alarmId)
                putExtra(EXTRA_LABEL, label)
                putExtra(EXTRA_SNOOZE_SECONDS, snoozeSeconds)
                putExtra(EXTRA_SNOOZE_COUNT, snoozeCount)
                putExtra(EXTRA_IS_TEST, isTest)
            }
            try {
                ContextCompat.startForegroundService(context, serviceIntent)
            } catch (_: Exception) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                ensureChannel(nm)
                nm.notify(
                    NOTIFICATION_ID,
                    buildAlarmNotification(context, alarmId, label, snoozeSeconds, snoozeCount, isTest)
                )
                startAudioAndVibration(context)
                notifyStateChanged(context)
            }
        }

        fun stopAlarm(context: Context) {
            stopMediaAndVibration()
            releaseWakeLock()
            AlarmStore.clearRingingState(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIFICATION_ID)
            try {
                context.stopService(Intent(context, AlarmService::class.java))
            } catch (_: Exception) {
            }
            notifyStateChanged(context)
        }

        fun notifyStateChanged(context: Context) {
            context.sendBroadcast(
                Intent(ACTION_ALARM_STATE_CHANGED).setPackage(context.packageName)
            )
        }

        fun stopMediaAndVibration() {
            try {
                mediaPlayer?.let {
                    if (it.isPlaying) it.stop()
                    it.release()
                }
            } catch (_: Exception) {
            }
            mediaPlayer = null

            try {
                fallbackRingtone?.let {
                    if (it.isPlaying) it.stop()
                }
            } catch (_: Exception) {
            }
            fallbackRingtone = null

            try {
                activeVibrator?.cancel()
            } catch (_: Exception) {
            }
            activeVibrator = null
        }

        private fun releaseWakeLock() {
            try {
                wakeLock?.let {
                    if (it.isHeld) it.release()
                }
            } catch (_: Exception) {
            }
            wakeLock = null
        }

        private fun startAudioAndVibration(context: Context) {
            stopMediaAndVibration()
            val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

            if (alarmUri != null) {
                var started = false
                try {
                    mediaPlayer = MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        setDataSource(context.applicationContext, alarmUri)
                        isLooping = true
                        prepare()
                        start()
                    }
                    started = true
                } catch (_: Exception) {
                    try {
                        mediaPlayer?.release()
                    } catch (_: Exception) {
                    }
                    mediaPlayer = null
                }

                if (!started) {
                    try {
                        fallbackRingtone = RingtoneManager.getRingtone(context.applicationContext, alarmUri)?.apply {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                isLooping = true
                            }
                            audioAttributes = AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                            play()
                        }
                    } catch (_: Exception) {
                    }
                }
            }

            try {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                    vm.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                }
                if (vibrator.hasVibrator()) {
                    activeVibrator = vibrator
                    val pattern = longArrayOf(0, 600, 450, 600, 800)
                    vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
                }
            } catch (_: Exception) {
            }
        }

        private fun ensureChannel(nm: NotificationManager) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "鬧鐘響鈴提醒",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "鬧鐘響起時的鎖屏全螢幕彈出與高優先級通知"
                    enableVibration(false)
                    setSound(null, null)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                nm.createNotificationChannel(channel)
            }
        }

        private fun buildAlarmNotification(
            context: Context,
            alarmId: Int,
            label: String,
            snoozeSeconds: Int,
            snoozeCount: Int,
            isTest: Boolean
        ): Notification {
            val fullScreenIntent = Intent(context, AlarmActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_ALARM_ID, alarmId)
                putExtra(EXTRA_LABEL, label)
                putExtra(EXTRA_SNOOZE_SECONDS, snoozeSeconds)
                putExtra(EXTRA_SNOOZE_COUNT, snoozeCount)
                putExtra(EXTRA_IS_TEST, isTest)
            }
            val fullScreenPi = PendingIntent.getActivity(
                context,
                90103,
                fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val snoozeIntent = Intent(context, AlarmActionReceiver::class.java).apply {
                action = AlarmActionReceiver.ACTION_SNOOZE
                putExtra(EXTRA_ALARM_ID, alarmId)
                putExtra(EXTRA_LABEL, label)
                putExtra(EXTRA_SNOOZE_SECONDS, snoozeSeconds)
                putExtra(EXTRA_SNOOZE_COUNT, snoozeCount)
                putExtra(EXTRA_IS_TEST, isTest)
            }
            val snoozePi = PendingIntent.getBroadcast(
                context,
                90101,
                snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val dismissIntent = Intent(context, AlarmActionReceiver::class.java).apply {
                action = AlarmActionReceiver.ACTION_DISMISS
                putExtra(EXTRA_ALARM_ID, alarmId)
                putExtra(EXTRA_IS_TEST, isTest)
            }
            val dismissPi = PendingIntent.getBroadcast(
                context,
                90102,
                dismissIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val snoozeText = AlarmScheduler.formatSnoozeDuration(snoozeSeconds)
            val title = if (snoozeCount > 0) "$label（重響第 $snoozeCount 次）" else label

            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title)
                .setContentText("按 ✕ 將於 $snoozeText 後重響，按 ✓ 確認關閉")
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(fullScreenPi)
                .setFullScreenIntent(fullScreenPi, true)
                .addAction(0, "✕ 重響（$snoozeText）", snoozePi)
                .addAction(0, "✓ 關閉", dismissPi)
                .build()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_ALARM) {
            stopMediaAndVibration()
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val alarmId = intent?.getIntExtra(EXTRA_ALARM_ID, AlarmStore.TEST_ALARM_ID)
            ?: AlarmStore.TEST_ALARM_ID
        val label = intent?.getStringExtra(EXTRA_LABEL) ?: "鬧鐘"
        val snoozeSeconds = intent?.getIntExtra(EXTRA_SNOOZE_SECONDS, 5) ?: 5
        val snoozeCount = intent?.getIntExtra(EXTRA_SNOOZE_COUNT, 0) ?: 0
        val isTest = intent?.getBooleanExtra(EXTRA_IS_TEST, false) ?: false

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureChannel(nm)
        val notification = buildAlarmNotification(this, alarmId, label, snoozeSeconds, snoozeCount, isTest)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        acquireWakeLock()
        AlarmStore.setRingingState(this, alarmId, label, snoozeSeconds, snoozeCount, isTest)
        startAudioAndVibration(this)
        notifyStateChanged(this)

        return START_NOT_STICKY
    }

    private fun acquireWakeLock() {
        releaseWakeLock()
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "XCheckAlarm:RingingLock").apply {
                acquire(10 * 60 * 1000L)
            }
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        stopMediaAndVibration()
        releaseWakeLock()
        super.onDestroy()
    }
}