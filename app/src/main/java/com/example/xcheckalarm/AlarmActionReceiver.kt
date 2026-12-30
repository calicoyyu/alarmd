package com.example.xcheckalarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

class AlarmActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_SNOOZE = "com.example.xcheckalarm.ACTION_SNOOZE"
        const val ACTION_DISMISS = "com.example.xcheckalarm.ACTION_DISMISS"
        const val ACTION_CANCEL_SNOOZE = "com.example.xcheckalarm.ACTION_CANCEL_SNOOZE"
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_SNOOZE -> {
                val alarmId = intent.getIntExtra(AlarmService.EXTRA_ALARM_ID, AlarmStore.TEST_ALARM_ID)
                val label = intent.getStringExtra(AlarmService.EXTRA_LABEL) ?: "鬧鐘"
                val snoozeSeconds = intent.getIntExtra(AlarmService.EXTRA_SNOOZE_SECONDS, 5)
                val snoozeCount = intent.getIntExtra(AlarmService.EXTRA_SNOOZE_COUNT, 0) + 1
                val isTest = intent.getBooleanExtra(AlarmService.EXTRA_IS_TEST, false)

                AlarmService.stopAlarm(context)
                AlarmScheduler.scheduleDelayed(
                    context = context,
                    delaySeconds = snoozeSeconds,
                    alarmId = alarmId,
                    label = label,
                    snoozeSeconds = snoozeSeconds,
                    snoozeCount = snoozeCount,
                    isTest = isTest
                )
                AlarmService.notifyStateChanged(context)

                val text = AlarmScheduler.formatSnoozeDuration(snoozeSeconds)
                Toast.makeText(context, "將於 $text 後重響", Toast.LENGTH_SHORT).show()
            }

            ACTION_DISMISS -> {
                val alarmId = intent.getIntExtra(AlarmService.EXTRA_ALARM_ID, AlarmStore.TEST_ALARM_ID)
                val isTest = intent.getBooleanExtra(AlarmService.EXTRA_IS_TEST, false)

                AlarmService.stopAlarm(context)
                AlarmScheduler.cancelDelayed(context)

                if (!isTest && alarmId > 0) {
                    AlarmScheduler.cancelAlarm(context, alarmId)
                    AlarmStore.setAlarmEnabled(context, alarmId, false)
                }

                AlarmService.notifyStateChanged(context)
                Toast.makeText(context, "鬧鐘已關閉", Toast.LENGTH_SHORT).show()
            }

            ACTION_CANCEL_SNOOZE -> {
                val snooze = AlarmStore.getSnoozeState(context)
                AlarmScheduler.cancelDelayed(context)
                if (snooze != null && !snooze.isTest && snooze.alarmId > 0) {
                    AlarmScheduler.cancelAlarm(context, snooze.alarmId)
                    AlarmStore.setAlarmEnabled(context, snooze.alarmId, false)
                }
                AlarmService.notifyStateChanged(context)
                Toast.makeText(context, "已取消重響", Toast.LENGTH_SHORT).show()
            }
        }
    }
}