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

            // 已準時響起，清除等待中的重響／鎖屏測試倒數狀態
            if (isSnooze || isTest) {
                AlarmStore.clearSnooze(context)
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
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            AlarmScheduler.rescheduleAllEnabled(context)
        }
    }
}