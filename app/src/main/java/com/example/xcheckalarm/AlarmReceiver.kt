package com.example.xcheckalarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "XCheckAlarm:TriggerLock")
        try {
            wakeLock.acquire(10_000L)

            val alarmId = intent.getIntExtra(AlarmService.EXTRA_ALARM_ID, AlarmStore.TEST_ALARM_ID)
            val label = intent.getStringExtra(AlarmService.EXTRA_LABEL) ?: "鬧鐘"
            val snoozeSeconds = intent.getIntExtra(AlarmService.EXTRA_SNOOZE_SECONDS, 5)
            val snoozeCount = intent.getIntExtra(AlarmService.EXTRA_SNOOZE_COUNT, 0)
            val isSnooze = intent.getBooleanExtra(AlarmService.EXTRA_IS_SNOOZE, false)
            val isTest = intent.getBooleanExtra(AlarmService.EXTRA_IS_TEST, false)

            if (isSnooze || isTest) {
                AlarmStore.clearSnooze(context)
            } else if (alarmId > 0) {
                // 重複鬧鐘響起時即先排定下一次觸發
                val item = AlarmStore.getAlarmById(context, alarmId)
                if (item != null && item.enabled && item.isRepeating()) {
                    AlarmScheduler.scheduleAlarm(
                        context = context,
                        item = item,
                        fromMillis = System.currentTimeMillis() + 2_000L
                    )
                }
            }

            AlarmService.start(
                context = context,
                alarmId = alarmId,
                label = label,
                snoozeSeconds = snoozeSeconds,
                snoozeCount = snoozeCount,
                isTest = isTest
            )
        } finally {
            if (wakeLock.isHeld) {
                try {
                    wakeLock.release()
                } catch (_: Exception) {
                }
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                AlarmScheduler.rescheduleAllEnabled(context)
            }
        }
    }
}