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

                var toastMessage = "鬧鐘已關閉"
                if (!isTest && alarmId > 0) {
                    val item = AlarmStore.getAlarmById(context, alarmId)
                    if (item != null && item.isRepeating()) {
                        if (item.enabled) {
                            AlarmScheduler.scheduleAlarm(
                                context = context,
                                item = item,
                                fromMillis = System.currentTimeMillis() + 2_000L
                            )
                            toastMessage = "已關閉這次鬧鐘，下次將於 ${AlarmScheduler.formatNextDateTime(item)}"
                        }
                    } else {
                        AlarmScheduler.cancelAlarm(context, alarmId)
                        AlarmStore.setAlarmEnabled(context, alarmId, false)
                    }
                }

                AlarmService.notifyStateChanged(context)
                Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
            }

            ACTION_CANCEL_SNOOZE -> {
                val snooze = AlarmStore.getSnoozeState(context)
                AlarmScheduler.cancelDelayed(context)

                var toastMessage = "已取消重響"
                if (snooze != null && !snooze.isTest && snooze.alarmId > 0) {
                    val item = AlarmStore.getAlarmById(context, snooze.alarmId)
                    if (item != null && item.isRepeating()) {
                        if (item.enabled) {
                            AlarmScheduler.scheduleAlarm(context, item)
                            toastMessage = "已取消重響，下次鬧鐘仍會正常響起"
                        }
                    } else {
                        AlarmScheduler.cancelAlarm(context, snooze.alarmId)
                        AlarmStore.setAlarmEnabled(context, snooze.alarmId, false)
                    }
                }

                AlarmService.notifyStateChanged(context)
                Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
            }
        }
    }
}