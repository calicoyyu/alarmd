package com.example.xcheckalarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Calendar
import java.util.Locale

enum class RepeatType(val storageKey: String) {
    ONCE("once"),
    WEEKLY("weekly"),
    INTERVAL("interval"),
    MONTHLY("monthly");

    companion object {
        fun fromKey(key: String?): RepeatType =
            entries.firstOrNull { it.storageKey == key } ?: ONCE
    }
}

data class AlarmItem(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val label: String,
    val snoozeSeconds: Int,
    val enabled: Boolean,
    val repeatType: RepeatType = RepeatType.ONCE,
    val repeatDaysMask: Int = 0,
    val intervalDays: Int = 2,
    val anchorDate: String = "",
    val monthlyDay: Int = 1
) {
    fun isRepeating(): Boolean = when (repeatType) {
        RepeatType.ONCE -> false
        RepeatType.WEEKLY -> (repeatDaysMask and AlarmStore.MASK_DAILY) != 0
        RepeatType.INTERVAL -> intervalDays >= 2
        RepeatType.MONTHLY -> true
    }
}

data class SnoozeState(
    val targetMillis: Long,
    val alarmId: Int,
    val label: String,
    val snoozeSeconds: Int,
    val snoozeCount: Int,
    val isTest: Boolean
)

data class RingingState(
    val isRinging: Boolean,
    val alarmId: Int,
    val label: String,
    val snoozeSeconds: Int,
    val snoozeCount: Int,
    val isTest: Boolean
)

object AlarmStore {
    private const val PREFS_NAME = "xcheck_alarm_prefs"
    private const val KEY_ALARMS = "alarms_json"
    private const val KEY_NEXT_ID = "next_alarm_id"
    private const val KEY_DARK_MODE = "dark_mode"
    private const val KEY_DEFAULT_SNOOZE = "default_snooze_seconds"

    private const val KEY_SNOOZE_TARGET = "snooze_target_ms"
    private const val KEY_SNOOZE_ALARM_ID = "snooze_alarm_id"
    private const val KEY_SNOOZE_LABEL = "snooze_label"
    private const val KEY_SNOOZE_SECONDS = "snooze_seconds"
    private const val KEY_SNOOZE_COUNT = "snooze_count"
    private const val KEY_SNOOZE_IS_TEST = "snooze_is_test"

    private const val KEY_RINGING = "is_ringing"
    private const val KEY_RING_ALARM_ID = "ring_alarm_id"
    private const val KEY_RING_LABEL = "ring_label"
    private const val KEY_RING_SNOOZE_SECONDS = "ring_snooze_seconds"
    private const val KEY_RING_SNOOZE_COUNT = "ring_snooze_count"
    private const val KEY_RING_IS_TEST = "ring_is_test"

    const val TEST_ALARM_ID = -1
    val SNOOZE_OPTIONS = listOf(5, 60, 300, 600, 900)

    const val BIT_MON = 1 shl 0
    const val BIT_TUE = 1 shl 1
    const val BIT_WED = 1 shl 2
    const val BIT_THU = 1 shl 3
    const val BIT_FRI = 1 shl 4
    const val BIT_SAT = 1 shl 5
    const val BIT_SUN = 1 shl 6

    const val MASK_WEEKDAYS = BIT_MON or BIT_TUE or BIT_WED or BIT_THU or BIT_FRI
    const val MASK_WEEKEND = BIT_SAT or BIT_SUN
    const val MASK_DAILY = MASK_WEEKDAYS or MASK_WEEKEND

    val WEEKDAY_BITS = listOf(BIT_MON, BIT_TUE, BIT_WED, BIT_THU, BIT_FRI, BIT_SAT, BIT_SUN)
    val WEEKDAY_LABELS = listOf("一", "二", "三", "四", "五", "六", "日")

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isDarkMode(context: Context): Boolean {
        val p = prefs(context)
        if (!p.contains(KEY_DARK_MODE)) {
            val nightMask = context.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK
            return nightMask == android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        return p.getBoolean(KEY_DARK_MODE, false)
    }

    fun setDarkMode(context: Context, dark: Boolean) {
        prefs(context).edit().putBoolean(KEY_DARK_MODE, dark).apply()
    }

    fun getDefaultSnoozeSeconds(context: Context): Int =
        prefs(context).getInt(KEY_DEFAULT_SNOOZE, 300)

    fun setDefaultSnoozeSeconds(context: Context, seconds: Int) {
        prefs(context).edit().putInt(KEY_DEFAULT_SNOOZE, seconds).apply()
    }

    fun nextAlarmId(context: Context): Int {
        val p = prefs(context)
        val id = p.getInt(KEY_NEXT_ID, 1)
        p.edit().putInt(KEY_NEXT_ID, id + 1).apply()
        return id
    }

    fun getAlarms(context: Context): List<AlarmItem> {
        val raw = prefs(context).getString(KEY_ALARMS, "[]") ?: "[]"
        val list = mutableListOf<AlarmItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val parsedType = RepeatType.fromKey(obj.optString("repeatType", RepeatType.ONCE.storageKey))
                val parsedMask = obj.optInt("repeatDaysMask", 0) and MASK_DAILY
                val normalizedType = if (parsedType == RepeatType.WEEKLY && parsedMask == 0) {
                    RepeatType.ONCE
                } else {
                    parsedType
                }
                list.add(
                    AlarmItem(
                        id = obj.getInt("id"),
                        hour = obj.getInt("hour"),
                        minute = obj.getInt("minute"),
                        label = obj.optString("label", "鬧鐘"),
                        snoozeSeconds = obj.optInt("snoozeSeconds", 300),
                        enabled = obj.optBoolean("enabled", true),
                        repeatType = normalizedType,
                        repeatDaysMask = if (normalizedType == RepeatType.WEEKLY) parsedMask else 0,
                        intervalDays = obj.optInt("intervalDays", 2).coerceIn(2, 365),
                        anchorDate = obj.optString("anchorDate", ""),
                        monthlyDay = obj.optInt("monthlyDay", 1).coerceIn(1, 31)
                    )
                )
            }
        } catch (_: Exception) {
        }
        return list.sortedWith(compareBy({ it.hour }, { it.minute }, { it.id }))
    }

    fun getAlarmById(context: Context, alarmId: Int): AlarmItem? =
        getAlarms(context).firstOrNull { it.id == alarmId }

    fun saveAlarms(context: Context, alarms: List<AlarmItem>) {
        val arr = JSONArray()
        for (a in alarms) {
            arr.put(
                JSONObject().apply {
                    put("id", a.id)
                    put("hour", a.hour)
                    put("minute", a.minute)
                    put("label", a.label)
                    put("snoozeSeconds", a.snoozeSeconds)
                    put("enabled", a.enabled)
                    put("repeatType", a.repeatType.storageKey)
                    put("repeatDaysMask", a.repeatDaysMask and MASK_DAILY)
                    put("intervalDays", a.intervalDays.coerceIn(2, 365))
                    put("anchorDate", a.anchorDate)
                    put("monthlyDay", a.monthlyDay.coerceIn(1, 31))
                }
            )
        }
        prefs(context).edit().putString(KEY_ALARMS, arr.toString()).apply()
    }

    fun upsertAlarm(context: Context, item: AlarmItem) {
        val current = getAlarms(context).toMutableList()
        val idx = current.indexOfFirst { it.id == item.id }
        if (idx >= 0) current[idx] = item else current.add(item)
        saveAlarms(context, current)
    }

    fun deleteAlarm(context: Context, alarmId: Int) {
        val updated = getAlarms(context).filterNot { it.id == alarmId }
        saveAlarms(context, updated)
    }

    fun setAlarmEnabled(context: Context, alarmId: Int, enabled: Boolean) {
        val updated = getAlarms(context).map {
            if (it.id == alarmId) it.copy(enabled = enabled) else it
        }
        saveAlarms(context, updated)
    }

    fun setSnoozeState(context: Context, state: SnoozeState) {
        prefs(context).edit()
            .putLong(KEY_SNOOZE_TARGET, state.targetMillis)
            .putInt(KEY_SNOOZE_ALARM_ID, state.alarmId)
            .putString(KEY_SNOOZE_LABEL, state.label)
            .putInt(KEY_SNOOZE_SECONDS, state.snoozeSeconds)
            .putInt(KEY_SNOOZE_COUNT, state.snoozeCount)
            .putBoolean(KEY_SNOOZE_IS_TEST, state.isTest)
            .apply()
    }

    fun getSnoozeState(context: Context): SnoozeState? {
        val p = prefs(context)
        val target = p.getLong(KEY_SNOOZE_TARGET, 0L)
        if (target <= 0L) return null
        return SnoozeState(
            targetMillis = target,
            alarmId = p.getInt(KEY_SNOOZE_ALARM_ID, TEST_ALARM_ID),
            label = p.getString(KEY_SNOOZE_LABEL, "鬧鐘") ?: "鬧鐘",
            snoozeSeconds = p.getInt(KEY_SNOOZE_SECONDS, 5),
            snoozeCount = p.getInt(KEY_SNOOZE_COUNT, 0),
            isTest = p.getBoolean(KEY_SNOOZE_IS_TEST, false)
        )
    }

    fun clearSnooze(context: Context) {
        prefs(context).edit()
            .remove(KEY_SNOOZE_TARGET)
            .remove(KEY_SNOOZE_ALARM_ID)
            .remove(KEY_SNOOZE_LABEL)
            .remove(KEY_SNOOZE_SECONDS)
            .remove(KEY_SNOOZE_COUNT)
            .remove(KEY_SNOOZE_IS_TEST)
            .apply()
    }

    fun setRingingState(
        context: Context,
        alarmId: Int,
        label: String,
        snoozeSeconds: Int,
        snoozeCount: Int,
        isTest: Boolean
    ) {
        prefs(context).edit()
            .putBoolean(KEY_RINGING, true)
            .putInt(KEY_RING_ALARM_ID, alarmId)
            .putString(KEY_RING_LABEL, label)
            .putInt(KEY_RING_SNOOZE_SECONDS, snoozeSeconds)
            .putInt(KEY_RING_SNOOZE_COUNT, snoozeCount)
            .putBoolean(KEY_RING_IS_TEST, isTest)
            .apply()
    }

    fun getRingingState(context: Context): RingingState {
        val p = prefs(context)
        return RingingState(
            isRinging = p.getBoolean(KEY_RINGING, false),
            alarmId = p.getInt(KEY_RING_ALARM_ID, TEST_ALARM_ID),
            label = p.getString(KEY_RING_LABEL, "鬧鐘") ?: "鬧鐘",
            snoozeSeconds = p.getInt(KEY_RING_SNOOZE_SECONDS, 5),
            snoozeCount = p.getInt(KEY_RING_SNOOZE_COUNT, 0),
            isTest = p.getBoolean(KEY_RING_IS_TEST, false)
        )
    }

    fun clearRingingState(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_RINGING, false)
            .apply()
    }
}

object AlarmScheduler {
    private const val REQ_SNOOZE_ALARM = 90001

    fun scheduleAlarm(
        context: Context,
        item: AlarmItem,
        fromMillis: Long = System.currentTimeMillis()
    ): Long {
        val triggerAt = nextTriggerMillis(item, fromMillis)
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra(AlarmService.EXTRA_ALARM_ID, item.id)
            putExtra(AlarmService.EXTRA_LABEL, item.label)
            putExtra(AlarmService.EXTRA_SNOOZE_SECONDS, item.snoozeSeconds)
            putExtra(AlarmService.EXTRA_SNOOZE_COUNT, 0)
            putExtra(AlarmService.EXTRA_IS_SNOOZE, false)
            putExtra(AlarmService.EXTRA_IS_TEST, false)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            item.id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        scheduleExact(context, triggerAt, pi)
        return triggerAt
    }

    fun cancelAlarm(context: Context, alarmId: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            alarmId,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            alarmManager.cancel(pi)
            pi.cancel()
        }
    }

    fun scheduleDelayed(
        context: Context,
        delaySeconds: Int,
        alarmId: Int,
        label: String,
        snoozeSeconds: Int,
        snoozeCount: Int,
        isTest: Boolean
    ): Long {
        val triggerAt = System.currentTimeMillis() + delaySeconds * 1000L
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra(AlarmService.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmService.EXTRA_LABEL, label)
            putExtra(AlarmService.EXTRA_SNOOZE_SECONDS, snoozeSeconds)
            putExtra(AlarmService.EXTRA_SNOOZE_COUNT, snoozeCount)
            putExtra(AlarmService.EXTRA_IS_SNOOZE, !isTest || snoozeCount > 0)
            putExtra(AlarmService.EXTRA_IS_TEST, isTest)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_SNOOZE_ALARM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        scheduleExact(context, triggerAt, pi)
        AlarmStore.setSnoozeState(
            context,
            SnoozeState(
                targetMillis = triggerAt,
                alarmId = alarmId,
                label = label,
                snoozeSeconds = snoozeSeconds,
                snoozeCount = snoozeCount,
                isTest = isTest
            )
        )
        return triggerAt
    }

    fun cancelDelayed(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_SNOOZE_ALARM,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            alarmManager.cancel(pi)
            pi.cancel()
        }
        AlarmStore.clearSnooze(context)
    }

    fun rescheduleAllEnabled(context: Context) {
        for (alarm in AlarmStore.getAlarms(context)) {
            if (alarm.enabled) {
                scheduleAlarm(context, alarm)
            }
        }
        val snooze = AlarmStore.getSnoozeState(context)
        if (snooze != null) {
            val remainingSec = ((snooze.targetMillis - System.currentTimeMillis()) / 1000L).toInt()
            if (remainingSec > 0) {
                scheduleDelayed(
                    context = context,
                    delaySeconds = remainingSec,
                    alarmId = snooze.alarmId,
                    label = snooze.label,
                    snoozeSeconds = snooze.snoozeSeconds,
                    snoozeCount = snooze.snoozeCount,
                    isTest = snooze.isTest
                )
            } else {
                AlarmStore.clearSnooze(context)
            }
        }
    }

    private fun scheduleExact(context: Context, triggerAtMillis: Long, pendingIntent: PendingIntent) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val showIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val showPi = PendingIntent.getActivity(
            context,
            90099,
            showIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        } else {
            val info = AlarmManager.AlarmClockInfo(triggerAtMillis, showPi)
            alarmManager.setAlarmClock(info, pendingIntent)
        }
    }

    fun calendarDayToBit(calendarDay: Int): Int = when (calendarDay) {
        Calendar.MONDAY -> AlarmStore.BIT_MON
        Calendar.TUESDAY -> AlarmStore.BIT_TUE
        Calendar.WEDNESDAY -> AlarmStore.BIT_WED
        Calendar.THURSDAY -> AlarmStore.BIT_THU
        Calendar.FRIDAY -> AlarmStore.BIT_FRI
        Calendar.SATURDAY -> AlarmStore.BIT_SAT
        Calendar.SUNDAY -> AlarmStore.BIT_SUN
        else -> 0
    }

    fun defaultAnchorDate(hour: Int, minute: Int, nowMillis: Long = System.currentTimeMillis()): String {
        val next = nextOnceMillis(hour, minute, nowMillis)
        return Instant.ofEpochMilli(next).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    }

    private fun parseAnchorDate(raw: String, fallbackHour: Int, fallbackMinute: Int, nowMillis: Long): LocalDate {
        if (raw.isNotBlank()) {
            try {
                return LocalDate.parse(raw)
            } catch (_: Exception) {
            }
        }
        return Instant.ofEpochMilli(nextOnceMillis(fallbackHour, fallbackMinute, nowMillis))
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
    }

    fun nextOnceMillis(hour: Int, minute: Int, nowMillis: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMillis) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
            cal.set(Calendar.HOUR_OF_DAY, hour)
            cal.set(Calendar.MINUTE, minute)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun nextTriggerMillis(item: AlarmItem, nowMillis: Long = System.currentTimeMillis()): Long {
        return when (item.repeatType) {
            RepeatType.ONCE -> nextOnceMillis(item.hour, item.minute, nowMillis)

            RepeatType.WEEKLY -> {
                val mask = item.repeatDaysMask and AlarmStore.MASK_DAILY
                if (mask == 0) return nextOnceMillis(item.hour, item.minute, nowMillis)

                val cal = Calendar.getInstance().apply {
                    timeInMillis = nowMillis
                    set(Calendar.HOUR_OF_DAY, item.hour)
                    set(Calendar.MINUTE, item.minute)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                for (offset in 0..7) {
                    if (cal.timeInMillis > nowMillis &&
                        (mask and calendarDayToBit(cal.get(Calendar.DAY_OF_WEEK))) != 0
                    ) {
                        return cal.timeInMillis
                    }
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                    cal.set(Calendar.HOUR_OF_DAY, item.hour)
                    cal.set(Calendar.MINUTE, item.minute)
                    cal.set(Calendar.SECOND, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                }
                nextOnceMillis(item.hour, item.minute, nowMillis)
            }

            RepeatType.INTERVAL -> {
                val interval = item.intervalDays.coerceIn(2, 365)
                val anchor = parseAnchorDate(item.anchorDate, item.hour, item.minute, nowMillis)
                val today = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalDate()
                val daysBetween = ChronoUnit.DAYS.between(anchor, today)
                var candidateDate = if (daysBetween < 0) {
                    anchor
                } else {
                    val rem = (daysBetween % interval).toInt()
                    if (rem == 0) today else today.plusDays((interval - rem).toLong())
                }
                val cal = Calendar.getInstance().apply {
                    set(candidateDate.year, candidateDate.monthValue - 1, candidateDate.dayOfMonth, item.hour, item.minute, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                if (cal.timeInMillis <= nowMillis) {
                    candidateDate = candidateDate.plusDays(interval.toLong())
                    cal.set(candidateDate.year, candidateDate.monthValue - 1, candidateDate.dayOfMonth, item.hour, item.minute, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                }
                cal.timeInMillis
            }

            RepeatType.MONTHLY -> {
                val targetDay = item.monthlyDay.coerceIn(1, 31)
                val nowCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
                val baseYear = nowCal.get(Calendar.YEAR)
                val baseMonth = nowCal.get(Calendar.MONTH)

                for (monthOffset in 0..2) {
                    val cal = Calendar.getInstance().apply {
                        set(Calendar.YEAR, baseYear)
                        set(Calendar.MONTH, baseMonth)
                        set(Calendar.DAY_OF_MONTH, 1)
                        add(Calendar.MONTH, monthOffset)
                        val maxDay = getActualMaximum(Calendar.DAY_OF_MONTH)
                        set(Calendar.DAY_OF_MONTH, targetDay.coerceAtMost(maxDay))
                        set(Calendar.HOUR_OF_DAY, item.hour)
                        set(Calendar.MINUTE, item.minute)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    if (cal.timeInMillis > nowMillis) {
                        return cal.timeInMillis
                    }
                }
                nextOnceMillis(item.hour, item.minute, nowMillis)
            }
        }
    }

    fun formatTime(hour: Int, minute: Int): String =
        String.format(Locale.US, "%02d:%02d", hour, minute)

    fun formatSnoozeDuration(seconds: Int): String = when {
        seconds < 60 -> "$seconds 秒"
        seconds % 60 == 0 -> "${seconds / 60} 分鐘"
        else -> "${seconds / 60} 分 ${seconds % 60} 秒"
    }

    fun formatSnoozeChip(seconds: Int): String = when (seconds) {
        5 -> "5 秒（測試）"
        else -> formatSnoozeDuration(seconds)
    }

    fun formatCountdown(remainingMillis: Long): String {
        val totalSec = ((remainingMillis + 999L) / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600
        val mins = (totalSec % 3600) / 60
        val secs = totalSec % 60
        return if (hours > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    fun formatRepeatSummary(item: AlarmItem): String = when (item.repeatType) {
        RepeatType.ONCE -> "單次"
        RepeatType.WEEKLY -> {
            val mask = item.repeatDaysMask and AlarmStore.MASK_DAILY
            when (mask) {
                0 -> "單次"
                AlarmStore.MASK_DAILY -> "每天"
                AlarmStore.MASK_WEEKDAYS -> "工作日"
                AlarmStore.MASK_WEEKEND -> "週末"
                else -> {
                    val days = AlarmStore.WEEKDAY_BITS.indices
                        .filter { (mask and AlarmStore.WEEKDAY_BITS[it]) != 0 }
                        .joinToString("、") { AlarmStore.WEEKDAY_LABELS[it] }
                    "每週$days"
                }
            }
        }
        RepeatType.INTERVAL -> "每 ${item.intervalDays.coerceIn(2, 365)} 天"
        RepeatType.MONTHLY -> "每月 ${item.monthlyDay.coerceIn(1, 31)} 號"
    }

    private fun weekdayChar(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
        DayOfWeek.MONDAY -> "一"
        DayOfWeek.TUESDAY -> "二"
        DayOfWeek.WEDNESDAY -> "三"
        DayOfWeek.THURSDAY -> "四"
        DayOfWeek.FRIDAY -> "五"
        DayOfWeek.SATURDAY -> "六"
        DayOfWeek.SUNDAY -> "日"
    }

    private fun formatRelativeDayLabel(nowMillis: Long, targetMillis: Long): String {
        val nowDate = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalDate()
        val targetDate = Instant.ofEpochMilli(targetMillis).atZone(ZoneId.systemDefault()).toLocalDate()
        val dayDiff = ChronoUnit.DAYS.between(nowDate, targetDate)
        val dayChar = weekdayChar(targetDate.dayOfWeek)
        return when (dayDiff) {
            0L -> "今天"
            1L -> "明天"
            2L -> "後天"
            else -> "${targetDate.monthValue}月${targetDate.dayOfMonth}日（週${dayChar}）"
        }
    }

    fun formatNextDateTime(item: AlarmItem): String {
        val now = System.currentTimeMillis()
        val target = nextTriggerMillis(item, now)
        val dayLabel = formatRelativeDayLabel(now, target)
        return "$dayLabel ${formatTime(item.hour, item.minute)}"
    }

    fun formatNextHint(item: AlarmItem): String {
        val now = System.currentTimeMillis()
        val target = nextTriggerMillis(item, now)
        val dayLabel = formatRelativeDayLabel(now, target)

        val diffMin = ((target - now + 59_999L) / 60_000L).coerceAtLeast(1L)
        val days = diffMin / (24L * 60L)
        val hours = (diffMin % (24L * 60L)) / 60L
        val mins = diffMin % 60L
        val remain = when {
            days > 0 && hours > 0 -> "${days} 天 ${hours} 小時後"
            days > 0 -> "${days} 天後"
            hours > 0 && mins > 0 -> "${hours} 小時 ${mins} 分後"
            hours > 0 -> "${hours} 小時後"
            else -> "${mins} 分鐘後"
        }
        return "$dayLabel · $remain"
    }
}

data class ThemePalette(
    val isDark: Boolean,
    val bg: Int,
    val card: Int,
    val cardElevated: Int,
    val border: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textMuted: Int,
    val accent: Int,
    val accentSoft: Int,
    val snooze: Int,
    val snoozeSoft: Int,
    val confirm: Int,
    val confirmSoft: Int,
    val warnBg: Int,
    val warnBorder: Int,
    val warnText: Int,
    val switchOffTrack: Int,
    val ripple: Int
) {
    companion object {
        fun of(dark: Boolean): ThemePalette = if (dark) {
            ThemePalette(
                isDark = true,
                bg = Color.parseColor("#0E1117"),
                card = Color.parseColor("#181C26"),
                cardElevated = Color.parseColor("#212635"),
                border = Color.parseColor("#293042"),
                textPrimary = Color.parseColor("#F3F4F6"),
                textSecondary = Color.parseColor("#AEB6C6"),
                textMuted = Color.parseColor("#757F94"),
                accent = Color.parseColor("#60A5FA"),
                accentSoft = Color.parseColor("#1C2C46"),
                snooze = Color.parseColor("#F87171"),
                snoozeSoft = Color.parseColor("#351D22"),
                confirm = Color.parseColor("#34D399"),
                confirmSoft = Color.parseColor("#163128"),
                warnBg = Color.parseColor("#2B2415"),
                warnBorder = Color.parseColor("#57431D"),
                warnText = Color.parseColor("#FCD34D"),
                switchOffTrack = Color.parseColor("#343B4D"),
                ripple = Color.parseColor("#2AFFFFFF")
            )
        } else {
            ThemePalette(
                isDark = false,
                bg = Color.parseColor("#F4F5F7"),
                card = Color.parseColor("#FFFFFF"),
                cardElevated = Color.parseColor("#F0F2F5"),
                border = Color.parseColor("#E5E7EB"),
                textPrimary = Color.parseColor("#111827"),
                textSecondary = Color.parseColor("#4B5563"),
                textMuted = Color.parseColor("#8A93A2"),
                accent = Color.parseColor("#2563EB"),
                accentSoft = Color.parseColor("#EBF2FF"),
                snooze = Color.parseColor("#EF4444"),
                snoozeSoft = Color.parseColor("#FEECEC"),
                confirm = Color.parseColor("#10B981"),
                confirmSoft = Color.parseColor("#E6F8F1"),
                warnBg = Color.parseColor("#FFF8E6"),
                warnBorder = Color.parseColor("#F3D58D"),
                warnText = Color.parseColor("#926008"),
                switchOffTrack = Color.parseColor("#D1D5DB"),
                ripple = Color.parseColor("#1A000000")
            )
        }
    }
}

object UiHelper {
    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun dpF(context: Context, value: Float): Float =
        value * context.resources.displayMetrics.density

    fun roundedBg(
        context: Context,
        fillColor: Int,
        radiusDp: Float,
        strokeColor: Int? = null,
        strokeWidthDp: Int = 1
    ): GradientDrawable = GradientDrawable().apply {
        setColor(fillColor)
        cornerRadius = dpF(context, radiusDp)
        if (strokeColor != null) {
            setStroke(dp(context, strokeWidthDp), strokeColor)
        }
    }

    fun rippleBg(
        context: Context,
        fillColor: Int,
        radiusDp: Float,
        rippleColor: Int,
        strokeColor: Int? = null,
        strokeWidthDp: Int = 1
    ): RippleDrawable {
        val content = roundedBg(context, fillColor, radiusDp, strokeColor, strokeWidthDp)
        return RippleDrawable(ColorStateList.valueOf(rippleColor), content, null)
    }
}