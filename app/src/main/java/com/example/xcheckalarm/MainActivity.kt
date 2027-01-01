package com.example.xcheckalarm

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.TimePicker
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private enum class SchedulePreset {
        ONCE,
        DAILY,
        WEEKDAYS,
        WEEKEND,
        CUSTOM_WEEKLY,
        INTERVAL,
        MONTHLY
    }

    private val handler = Handler(Looper.getMainLooper())
    private var receiverRegistered = false

    private var clockTextView: TextView? = null
    private var dateTextView: TextView? = null
    private var snoozeBannerCard: LinearLayout? = null
    private var snoozeCountdownText: TextView? = null
    private var snoozeBannerTitle: TextView? = null

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            renderAll()
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            updateClockAndCountdown()
            handler.postDelayed(this, 500L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()
        renderAll()

        ContextCompat.registerReceiver(
            this,
            stateReceiver,
            IntentFilter(AlarmService.ACTION_ALARM_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true
    }

    override fun onResume() {
        super.onResume()
        renderAll()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        if (receiverRegistered) {
            try {
                unregisterReceiver(stateReceiver)
            } catch (_: Exception) {
            }
            receiverRegistered = false
        }
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        renderAll()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 200)
            }
        }
    }

    private fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).areNotificationsEnabled()
        }
    }

    private fun hasExactAlarmPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
        } else {
            true
        }
    }

    private fun hasFullScreenIntentPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).canUseFullScreenIntent()
        } else {
            true
        }
    }

    private fun openAppSettingsFallback(primary: Intent) {
        try {
            startActivity(primary)
        } catch (_: Exception) {
            try {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:$packageName")
                    }
                )
            } catch (_: Exception) {
            }
        }
    }

    private fun renderAll() {
        val isDark = AlarmStore.isDarkMode(this)
        val p = ThemePalette.of(isDark)

        @Suppress("DEPRECATION")
        window.statusBarColor = p.bg
        @Suppress("DEPRECATION")
        window.navigationBarColor = p.bg
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !p.isDark
            isAppearanceLightNavigationBars = !p.isDark
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val hPad = UiHelper.dp(this@MainActivity, 18)
            setPadding(hPad, UiHelper.dp(this@MainActivity, 16), hPad, UiHelper.dp(this@MainActivity, 28))
        }

        content.addView(buildHeader(p))
        content.addView(spacer(14))

        val permCard = buildPermissionBanner(p)
        if (permCard != null) {
            content.addView(permCard)
            content.addView(spacer(12))
        }

        val ringState = AlarmStore.getRingingState(this)
        if (ringState.isRinging) {
            content.addView(buildRingingBanner(p, ringState))
            content.addView(spacer(12))
        }

        snoozeBannerCard = buildSnoozeBanner(p)
        content.addView(snoozeBannerCard)

        content.addView(buildClockCard(p))
        content.addView(spacer(14))

        content.addView(buildSnoozeSelectorCard(p))
        content.addView(spacer(18))

        content.addView(buildAlarmListHeader(p))
        content.addView(spacer(10))

        val alarms = AlarmStore.getAlarms(this)
        if (alarms.isEmpty()) {
            content.addView(buildEmptyCard(p))
        } else {
            for ((index, alarm) in alarms.withIndex()) {
                content.addView(buildAlarmCard(p, alarm))
                if (index < alarms.size - 1) content.addView(spacer(10))
            }
        }

        content.addView(spacer(16))
        content.addView(buildBatteryTip(p))

        scroll.addView(
            content,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(root)
        updateClockAndCountdown()
    }

    private fun buildHeader(p: ThemePalette): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val title = TextView(this).apply {
            text = "鬧鐘"
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p.textPrimary)
        }
        val subtitle = TextView(this).apply {
            text = "✕ 重響倒數 · ✓ 確認關閉"
            textSize = 12f
            setTextColor(p.textMuted)
        }
        titleCol.addView(title)
        titleCol.addView(subtitle)

        val themeBtn = TextView(this).apply {
            text = if (p.isDark) "☀" else "☾"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(p.textPrimary)
            background = UiHelper.rippleBg(this@MainActivity, p.card, 12f, p.ripple, p.border)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                AlarmStore.setDarkMode(this@MainActivity, !p.isDark)
                renderAll()
            }
        }
        val themeLp = LinearLayout.LayoutParams(UiHelper.dp(this, 42), UiHelper.dp(this, 40)).apply {
            rightMargin = UiHelper.dp(this@MainActivity, 8)
        }

        val testBtn = TextView(this).apply {
            text = "立即試響"
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = UiHelper.rippleBg(this@MainActivity, p.accent, 12f, Color.parseColor("#33FFFFFF"))
            setPadding(UiHelper.dp(this@MainActivity, 14), 0, UiHelper.dp(this@MainActivity, 14), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener { triggerImmediateTest() }
        }
        val testLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            UiHelper.dp(this, 40)
        )

        row.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(themeBtn, themeLp)
        row.addView(testBtn, testLp)
        return row
    }

    private fun buildPermissionBanner(p: ThemePalette): LinearLayout? {
        val missingNotif = !hasNotificationPermission()
        val missingExact = !hasExactAlarmPermission()
        val missingFullScreen = !hasFullScreenIntentPermission()
        if (!missingNotif && !missingExact && !missingFullScreen) return null

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiHelper.roundedBg(this@MainActivity, p.warnBg, 16f, p.warnBorder)
            val pad = UiHelper.dp(this@MainActivity, 14)
            setPadding(pad, pad, pad, pad)
        }
        card.addView(TextView(this).apply {
            text = "需要完成以下權限，鎖屏彈出才會正常運作"
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p.warnText)
        })
        card.addView(spacer(8))

        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (missingNotif) {
            btns.addView(createWarnPill(p, "開啟通知") {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 200)
                } else {
                    openAppSettingsFallback(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                        }
                    )
                }
            })
        }
        if (missingExact) {
            btns.addView(createWarnPill(p, "精準鬧鐘") {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    openAppSettingsFallback(
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                            data = Uri.parse("package:$packageName")
                        }
                    )
                }
            })
        }
        if (missingFullScreen) {
            btns.addView(createWarnPill(p, "鎖屏全螢幕") {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    openAppSettingsFallback(
                        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                            data = Uri.parse("package:$packageName")
                        }
                    )
                }
            })
        }

        val hScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        hScroll.addView(btns)
        card.addView(hScroll)
        return card
    }

    private fun createWarnPill(p: ThemePalette, text: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 12f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p.warnText)
            background = UiHelper.rippleBg(
                this@MainActivity,
                p.card,
                999f,
                p.ripple,
                p.warnBorder
            )
            setPadding(
                UiHelper.dp(this@MainActivity, 12),
                UiHelper.dp(this@MainActivity, 6),
                UiHelper.dp(this@MainActivity, 12),
                UiHelper.dp(this@MainActivity, 6)
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                rightMargin = UiHelper.dp(this@MainActivity, 8)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun buildRingingBanner(p: ThemePalette, ringState: RingingState): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiHelper.rippleBg(this@MainActivity, p.snoozeSoft, 16f, p.ripple, p.snooze)
            val pad = UiHelper.dp(this@MainActivity, 14)
            setPadding(pad, pad, pad, pad)
            setOnClickListener { openAlarmActivity(ringState) }
        }
        val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textCol.addView(TextView(this).apply {
            text = "正在響鈴：${ringState.label}"
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p.snooze)
        })
        textCol.addView(TextView(this).apply {
            text = "點此開啟全螢幕 ✕ / ✓ 操作畫面"
            textSize = 12f
            setTextColor(p.textSecondary)
        })
        val openBtn = TextView(this).apply {
            text = "開啟"
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = UiHelper.roundedBg(this@MainActivity, p.snooze, 10f)
            setPadding(
                UiHelper.dp(this@MainActivity, 14),
                UiHelper.dp(this@MainActivity, 7),
                UiHelper.dp(this@MainActivity, 14),
                UiHelper.dp(this@MainActivity, 7)
            )
        }
        card.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(openBtn)
        return card
    }

    private fun buildSnoozeBanner(p: ThemePalette): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiHelper.roundedBg(this@MainActivity, p.accentSoft, 16f, p.accent)
            val pad = UiHelper.dp(this@MainActivity, 14)
            setPadding(pad, pad, pad, pad)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = UiHelper.dp(this@MainActivity, 12)
            }
        }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        snoozeBannerTitle = TextView(this).apply {
            text = "重響倒數中"
            textSize = 12f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p.accent)
        }
        snoozeCountdownText = TextView(this).apply {
            text = "00:00"
            textSize = 26f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            fontFeatureSettings = "tnum"
            setTextColor(p.textPrimary)
        }
        left.addView(snoozeBannerTitle)
        left.addView(snoozeCountdownText)

        val cancelBtn = TextView(this).apply {
            text = "✓ 取消"
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p.confirm)
            background = UiHelper.rippleBg(this@MainActivity, p.card, 10f, p.ripple, p.confirm)
            setPadding(
                UiHelper.dp(this@MainActivity, 14),
                UiHelper.dp(this@MainActivity, 8),
                UiHelper.dp(this@MainActivity, 14),
                UiHelper.dp(this@MainActivity, 8)
            )
            setOnClickListener {
                sendBroadcast(
                    Intent(this@MainActivity, AlarmActionReceiver::class.java).apply {
                        action = AlarmActionReceiver.ACTION_CANCEL_SNOOZE
                    }
                )
            }
        }

        card.addView(left, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(cancelBtn)
        return card
    }

    private fun buildClockCard(p: ThemePalette): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = UiHelper.roundedBg(this@MainActivity, p.card, 20f, p.border)
            setPadding(
                UiHelper.dp(this@MainActivity, 20),
                UiHelper.dp(this@MainActivity, 24),
                UiHelper.dp(this@MainActivity, 20),
                UiHelper.dp(this@MainActivity, 24)
            )
        }
        clockTextView = TextView(this).apply {
            text = "00:00:00"
            textSize = 44f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            fontFeatureSettings = "tnum"
            setTextColor(p.textPrimary)
            gravity = Gravity.CENTER
        }
        dateTextView = TextView(this).apply {
            text = ""
            textSize = 13f
            setTextColor(p.textSecondary)
            gravity = Gravity.CENTER
            setPadding(0, UiHelper.dp(this@MainActivity, 4), 0, 0)
        }
        card.addView(clockTextView)
        card.addView(dateTextView)
        return card
    }

    private fun buildSnoozeSelectorCard(p: ThemePalette): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiHelper.roundedBg(this@MainActivity, p.card, 18f, p.border)
            val pad = UiHelper.dp(this@MainActivity, 16)
            setPadding(pad, pad, pad, pad)
        }
        card.addView(TextView(this).apply {
            text = "預設重響間隔（按 ✕ 後再響）"
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p.textSecondary)
        })
        card.addView(spacer(10))

        val selected = AlarmStore.getDefaultSnoozeSeconds(this)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (sec in AlarmStore.SNOOZE_OPTIONS) {
            val active = sec == selected
            val chip = TextView(this).apply {
                text = AlarmScheduler.formatSnoozeChip(sec)
                textSize = 13f
                typeface = Typeface.create(Typeface.DEFAULT, if (active) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (active) p.accent else p.textSecondary)
                background = UiHelper.rippleBg(
                    this@MainActivity,
                    if (active) p.accentSoft else p.cardElevated,
                    999f,
                    p.ripple,
                    if (active) p.accent else null
                )
                setPadding(
                    UiHelper.dp(this@MainActivity, 13),
                    UiHelper.dp(this@MainActivity, 8),
                    UiHelper.dp(this@MainActivity, 13),
                    UiHelper.dp(this@MainActivity, 8)
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    rightMargin = UiHelper.dp(this@MainActivity, 8)
                }
                setOnClickListener {
                    AlarmStore.setDefaultSnoozeSeconds(this@MainActivity, sec)
                    renderAll()
                }
            }
            row.addView(chip)
        }
        val hScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        hScroll.addView(row)
        card.addView(hScroll)
        card.addView(spacer(12))

        val lockTestBtn = TextView(this).apply {
            text = "5 秒後鎖屏測試（點擊後立刻按電源鍵鎖定）"
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p.textPrimary)
            gravity = Gravity.CENTER
            background = UiHelper.rippleBg(this@MainActivity, p.cardElevated, 12f, p.ripple, p.border)
            setPadding(
                UiHelper.dp(this@MainActivity, 12),
                UiHelper.dp(this@MainActivity, 10),
                UiHelper.dp(this@MainActivity, 12),
                UiHelper.dp(this@MainActivity, 10)
            )
            setOnClickListener { scheduleLockScreenTest() }
        }
        card.addView(lockTestBtn)
        return card
    }

    private fun buildAlarmListHeader(p: ThemePalette): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            val count = AlarmStore.getAlarms(this@MainActivity).size
            text = if (count > 0) "我的鬧鐘（$count）" else "我的鬧鐘"
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p.textPrimary)
        }
        val addBtn = TextView(this).apply {
            text = "+ 新增鬧鐘"
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p.accent)
            background = UiHelper.rippleBg(this@MainActivity, p.accentSoft, 999f, p.ripple, p.accent)
            setPadding(
                UiHelper.dp(this@MainActivity, 14),
                UiHelper.dp(this@MainActivity, 7),
                UiHelper.dp(this@MainActivity, 14),
                UiHelper.dp(this@MainActivity, 7)
            )
            setOnClickListener { showAlarmEditorDialog(null) }
        }
        row.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(addBtn)
        return row
    }

    private fun buildEmptyCard(p: ThemePalette): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = UiHelper.roundedBg(this@MainActivity, p.card, 18f, p.border)
            val pad = UiHelper.dp(this@MainActivity, 26)
            setPadding(pad, pad, pad, pad)
        }
        card.addView(TextView(this).apply {
            text = "還沒有設定鬧鐘"
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p.textSecondary)
            gravity = Gravity.CENTER
        })
        card.addView(TextView(this).apply {
            text = "點右上角「+ 新增鬧鐘」，支援每天、工作日、每週、每 N 天與每月排程"
            textSize = 13f
            setTextColor(p.textMuted)
            gravity = Gravity.CENTER
            setPadding(0, UiHelper.dp(this@MainActivity, 6), 0, 0)
        })
        return card
    }

    private fun buildAlarmCard(p: ThemePalette, item: AlarmItem): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiHelper.rippleBg(this@MainActivity, p.card, 18f, p.ripple, p.border)
            val pad = UiHelper.dp(this@MainActivity, 16)
            setPadding(pad, pad, pad, pad)
            alpha = if (item.enabled) 1f else 0.72f
            setOnClickListener { showAlarmEditorDialog(item) }
        }

        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val timeText = TextView(this).apply {
            text = AlarmScheduler.formatTime(item.hour, item.minute)
            textSize = 32f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            fontFeatureSettings = "tnum"
            setTextColor(p.textPrimary)
        }
        val repeatBadge = TextView(this).apply {
            val isRep = item.isRepeating()
            text = AlarmScheduler.formatRepeatSummary(item)
            textSize = 11f
            typeface = Typeface.create(Typeface.DEFAULT, if (isRep) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(if (isRep && item.enabled) p.accent else p.textMuted)
            background = UiHelper.roundedBg(
                this@MainActivity,
                if (isRep && item.enabled) p.accentSoft else p.cardElevated,
                999f
            )
            setPadding(
                UiHelper.dp(this@MainActivity, 8),
                UiHelper.dp(this@MainActivity, 3),
                UiHelper.dp(this@MainActivity, 8),
                UiHelper.dp(this@MainActivity, 3)
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = UiHelper.dp(this@MainActivity, 10)
            }
        }
        topRow.addView(timeText)
        topRow.addView(repeatBadge)

        val metaText = TextView(this).apply {
            val snoozeText = AlarmScheduler.formatSnoozeDuration(item.snoozeSeconds)
            text = "${item.label} · 重響 $snoozeText"
            textSize = 12f
            setTextColor(p.textSecondary)
        }
        val nextText = TextView(this).apply {
            text = if (item.enabled) "下次：${AlarmScheduler.formatNextHint(item)}" else "已停用"
            textSize = 12f
            setTextColor(if (item.enabled) p.textMuted else p.textMuted)
            setPadding(0, UiHelper.dp(this@MainActivity, 2), 0, 0)
        }
        left.addView(topRow)
        left.addView(metaText)
        left.addView(nextText)

        val deleteBtn = TextView(this).apply {
            text = "刪除"
            textSize = 12f
            setTextColor(p.snooze)
            background = UiHelper.rippleBg(this@MainActivity, p.snoozeSoft, 8f, p.ripple)
            setPadding(
                UiHelper.dp(this@MainActivity, 10),
                UiHelper.dp(this@MainActivity, 6),
                UiHelper.dp(this@MainActivity, 10),
                UiHelper.dp(this@MainActivity, 6)
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                rightMargin = UiHelper.dp(this@MainActivity, 10)
            }
            setOnClickListener {
                AlarmScheduler.cancelAlarm(this@MainActivity, item.id)
                AlarmStore.deleteAlarm(this@MainActivity, item.id)
                renderAll()
            }
        }

        val toggle = Switch(this).apply {
            setOnCheckedChangeListener(null)
            isChecked = item.enabled
            thumbTintList = ColorStateList.valueOf(if (item.enabled) p.accent else Color.WHITE)
            trackTintList = ColorStateList.valueOf(if (item.enabled) p.accentSoft else p.switchOffTrack)
            setOnCheckedChangeListener { _, checked ->
                if (checked && !hasExactAlarmPermission()) {
                    isChecked = false
                    Toast.makeText(this@MainActivity, "請先允許「精準鬧鐘」權限", Toast.LENGTH_SHORT).show()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        openAppSettingsFallback(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                data = Uri.parse("package:$packageName")
                            }
                        )
                    }
                    return@setOnCheckedChangeListener
                }
                val updated = item.copy(enabled = checked)
                AlarmStore.upsertAlarm(this@MainActivity, updated)
                if (checked) {
                    AlarmScheduler.scheduleAlarm(this@MainActivity, updated)
                } else {
                    AlarmScheduler.cancelAlarm(this@MainActivity, updated.id)
                }
                renderAll()
            }
        }

        card.addView(left, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(deleteBtn)
        card.addView(toggle)
        return card
    }

    private fun buildBatteryTip(p: ThemePalette): TextView {
        return TextView(this).apply {
            text = "提醒：若重響倒數或鎖屏彈出被系統延遲，點此前往電池設定將本 App 設為「不受限制」"
            textSize = 12f
            setTextColor(p.textMuted)
            gravity = Gravity.CENTER
            background = UiHelper.rippleBg(this@MainActivity, Color.TRANSPARENT, 10f, p.ripple)
            setPadding(
                UiHelper.dp(this@MainActivity, 10),
                UiHelper.dp(this@MainActivity, 10),
                UiHelper.dp(this@MainActivity, 10),
                UiHelper.dp(this@MainActivity, 10)
            )
            setOnClickListener {
                openAppSettingsFallback(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
    }

    private fun detectPreset(type: RepeatType, mask: Int): SchedulePreset = when (type) {
        RepeatType.ONCE -> SchedulePreset.ONCE
        RepeatType.INTERVAL -> SchedulePreset.INTERVAL
        RepeatType.MONTHLY -> SchedulePreset.MONTHLY
        RepeatType.WEEKLY -> when (mask and AlarmStore.MASK_DAILY) {
            0 -> SchedulePreset.ONCE
            AlarmStore.MASK_DAILY -> SchedulePreset.DAILY
            AlarmStore.MASK_WEEKDAYS -> SchedulePreset.WEEKDAYS
            AlarmStore.MASK_WEEKEND -> SchedulePreset.WEEKEND
            else -> SchedulePreset.CUSTOM_WEEKLY
        }
    }

    private fun showAlarmEditorDialog(existing: AlarmItem?) {
        val isDark = AlarmStore.isDarkMode(this)
        val p = ThemePalette.of(isDark)
        val cal = Calendar.getInstance().apply { add(Calendar.MINUTE, 1) }

        var selectedSnooze = existing?.snoozeSeconds ?: AlarmStore.getDefaultSnoozeSeconds(this)
        var selectedType = existing?.repeatType ?: RepeatType.ONCE
        var selectedMask = (existing?.repeatDaysMask ?: 0) and AlarmStore.MASK_DAILY
        var selectedInterval = (existing?.intervalDays ?: 2).coerceIn(2, 365)
        var selectedMonthlyDay = (existing?.monthlyDay ?: cal.get(Calendar.DAY_OF_MONTH)).coerceIn(1, 31)

        val dialogScroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = UiHelper.dp(this@MainActivity, 18)
            setPadding(pad, UiHelper.dp(this@MainActivity, 10), pad, UiHelper.dp(this@MainActivity, 6))
        }

        val timePicker = TimePicker(this).apply {
            setIs24HourView(true)
            hour = existing?.hour ?: cal.get(Calendar.HOUR_OF_DAY)
            minute = existing?.minute ?: cal.get(Calendar.MINUTE)
        }
        container.addView(timePicker)

        val labelInput = EditText(this).apply {
            hint = "標籤（選填，例如：起床、吃藥）"
            inputType = InputType.TYPE_CLASS_TEXT
            setText(existing?.label ?: "")
            setTextColor(p.textPrimary)
            setHintTextColor(p.textMuted)
        }
        container.addView(spacer(6))
        container.addView(labelInput)
        container.addView(spacer(14))

        // 重複排程區
        container.addView(TextView(this).apply {
            text = "重複排程"
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p.textSecondary)
        })
        container.addView(spacer(8))

        val presetButtons = mutableListOf<Pair<SchedulePreset, TextView>>()
        val weekdayButtons = mutableListOf<Pair<Int, TextView>>()
        val intervalQuickButtons = mutableListOf<Pair<Int, TextView>>()
        val monthlyQuickButtons = mutableListOf<Pair<Int, TextView>>()

        val weekdaySection = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiHelper.dp(this@MainActivity, 10) }
        }

        val intervalSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiHelper.dp(this@MainActivity, 10) }
        }
        val intervalValueText = TextView(this).apply {
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p.textPrimary)
            gravity = Gravity.CENTER
        }

        val monthlySection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiHelper.dp(this@MainActivity, 10) }
        }
        val monthlyValueText = TextView(this).apply {
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p.textPrimary)
            gravity = Gravity.CENTER
        }

        val previewText = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p.accent)
            background = UiHelper.roundedBg(this@MainActivity, p.accentSoft, 10f)
            setPadding(
                UiHelper.dp(this@MainActivity, 12),
                UiHelper.dp(this@MainActivity, 8),
                UiHelper.dp(this@MainActivity, 12),
                UiHelper.dp(this@MainActivity, 8)
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiHelper.dp(this@MainActivity, 10) }
        }

        fun resolveAnchorForInterval(): String {
            return if (
                existing != null &&
                existing.repeatType == RepeatType.INTERVAL &&
                existing.hour == timePicker.hour &&
                existing.minute == timePicker.minute &&
                existing.intervalDays == selectedInterval &&
                existing.anchorDate.isNotBlank()
            ) {
                existing.anchorDate
            } else {
                AlarmScheduler.defaultAnchorDate(timePicker.hour, timePicker.minute)
            }
        }

        fun refreshScheduleUi() {
            val activePreset = detectPreset(selectedType, selectedMask)
            for ((preset, tv) in presetButtons) {
                val active = preset == activePreset
                tv.setTextColor(if (active) p.accent else p.textSecondary)
                tv.typeface = Typeface.create(Typeface.DEFAULT, if (active) Typeface.BOLD else Typeface.NORMAL)
                tv.background = UiHelper.roundedBg(
                    this@MainActivity,
                    if (active) p.accentSoft else p.cardElevated,
                    999f,
                    if (active) p.accent else null
                )
            }

            weekdaySection.visibility = if (selectedType == RepeatType.WEEKLY) View.VISIBLE else View.GONE
            intervalSection.visibility = if (selectedType == RepeatType.INTERVAL) View.VISIBLE else View.GONE
            monthlySection.visibility = if (selectedType == RepeatType.MONTHLY) View.VISIBLE else View.GONE

            for ((bit, tv) in weekdayButtons) {
                val selected = (selectedMask and bit) != 0
                tv.setTextColor(if (selected) Color.WHITE else p.textSecondary)
                tv.typeface = Typeface.create(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
                tv.background = UiHelper.roundedBg(
                    this@MainActivity,
                    if (selected) p.accent else p.cardElevated,
                    999f
                )
            }

            intervalValueText.text = "每 $selectedInterval 天"
            for ((d, tv) in intervalQuickButtons) {
                val active = d == selectedInterval
                tv.setTextColor(if (active) p.accent else p.textSecondary)
                tv.typeface = Typeface.create(Typeface.DEFAULT, if (active) Typeface.BOLD else Typeface.NORMAL)
                tv.background = UiHelper.roundedBg(
                    this@MainActivity,
                    if (active) p.accentSoft else p.cardElevated,
                    999f,
                    if (active) p.accent else null
                )
            }

            monthlyValueText.text = "每月 $selectedMonthlyDay 號"
            for ((d, tv) in monthlyQuickButtons) {
                val active = d == selectedMonthlyDay
                tv.setTextColor(if (active) p.accent else p.textSecondary)
                tv.typeface = Typeface.create(Typeface.DEFAULT, if (active) Typeface.BOLD else Typeface.NORMAL)
                tv.background = UiHelper.roundedBg(
                    this@MainActivity,
                    if (active) p.accentSoft else p.cardElevated,
                    999f,
                    if (active) p.accent else null
                )
            }

            val previewItem = AlarmItem(
                id = 0,
                hour = timePicker.hour,
                minute = timePicker.minute,
                label = "",
                snoozeSeconds = selectedSnooze,
                enabled = true,
                repeatType = selectedType,
                repeatDaysMask = if (selectedType == RepeatType.WEEKLY) selectedMask else 0,
                intervalDays = selectedInterval,
                anchorDate = if (selectedType == RepeatType.INTERVAL) resolveAnchorForInterval() else "",
                monthlyDay = selectedMonthlyDay
            )
            previewText.text = "${AlarmScheduler.formatRepeatSummary(previewItem)} · 下次：${AlarmScheduler.formatNextDateTime(previewItem)}"
        }

        fun makePresetChip(preset: SchedulePreset, label: String): TextView {
            return TextView(this).apply {
                text = label
                textSize = 12f
                setPadding(
                    UiHelper.dp(this@MainActivity, 12),
                    UiHelper.dp(this@MainActivity, 7),
                    UiHelper.dp(this@MainActivity, 12),
                    UiHelper.dp(this@MainActivity, 7)
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = UiHelper.dp(this@MainActivity, 6) }
                setOnClickListener {
                    when (preset) {
                        SchedulePreset.ONCE -> {
                            selectedType = RepeatType.ONCE
                            selectedMask = 0
                        }
                        SchedulePreset.DAILY -> {
                            selectedType = RepeatType.WEEKLY
                            selectedMask = AlarmStore.MASK_DAILY
                        }
                        SchedulePreset.WEEKDAYS -> {
                            selectedType = RepeatType.WEEKLY
                            selectedMask = AlarmStore.MASK_WEEKDAYS
                        }
                        SchedulePreset.WEEKEND -> {
                            selectedType = RepeatType.WEEKLY
                            selectedMask = AlarmStore.MASK_WEEKEND
                        }
                        SchedulePreset.CUSTOM_WEEKLY -> {
                            selectedType = RepeatType.WEEKLY
                            if (selectedMask == 0 ||
                                selectedMask == AlarmStore.MASK_DAILY ||
                                selectedMask == AlarmStore.MASK_WEEKDAYS ||
                                selectedMask == AlarmStore.MASK_WEEKEND
                            ) {
                                val todayBit = AlarmScheduler.calendarDayToBit(Calendar.getInstance().get(Calendar.DAY_OF_WEEK))
                                selectedMask = if (selectedMask == 0) todayBit else selectedMask
                            }
                        }
                        SchedulePreset.INTERVAL -> {
                            selectedType = RepeatType.INTERVAL
                        }
                        SchedulePreset.MONTHLY -> {
                            selectedType = RepeatType.MONTHLY
                        }
                    }
                    refreshScheduleUi()
                }
            }.also { presetButtons.add(preset to it) }
        }

        val presetRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        presetRow1.addView(makePresetChip(SchedulePreset.ONCE, "單次"))
        presetRow1.addView(makePresetChip(SchedulePreset.DAILY, "每天"))
        presetRow1.addView(makePresetChip(SchedulePreset.WEEKDAYS, "工作日"))
        presetRow1.addView(makePresetChip(SchedulePreset.WEEKEND, "週末"))
        val presetScroll1 = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        presetScroll1.addView(presetRow1)
        container.addView(presetScroll1)

        container.addView(spacer(6))

        val presetRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        presetRow2.addView(makePresetChip(SchedulePreset.CUSTOM_WEEKLY, "每週自訂"))
        presetRow2.addView(makePresetChip(SchedulePreset.INTERVAL, "每 N 天"))
        presetRow2.addView(makePresetChip(SchedulePreset.MONTHLY, "每月"))
        val presetScroll2 = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        presetScroll2.addView(presetRow2)
        container.addView(presetScroll2)

        // 星期一～日複選按鈕
        for (i in AlarmStore.WEEKDAY_BITS.indices) {
            val bit = AlarmStore.WEEKDAY_BITS[i]
            val slot = LinearLayout(this).apply {
                gravity = Gravity.CENTER
            }
            val circleSize = UiHelper.dp(this, 34)
            val btn = TextView(this).apply {
                text = AlarmStore.WEEKDAY_LABELS[i]
                textSize = 13f
                gravity = Gravity.CENTER
                setOnClickListener {
                    val toggled = selectedMask xor bit
                    if (toggled == 0) {
                        selectedType = RepeatType.ONCE
                        selectedMask = 0
                    } else {
                        selectedType = RepeatType.WEEKLY
                        selectedMask = toggled
                    }
                    refreshScheduleUi()
                }
            }
            weekdayButtons.add(bit to btn)
            slot.addView(btn, LinearLayout.LayoutParams(circleSize, circleSize))
            weekdaySection.addView(slot, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        container.addView(weekdaySection)

        // 每 N 天調整區
        val intervalQuickRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (d in listOf(2, 3, 4, 5, 7, 14)) {
            val tv = TextView(this).apply {
                text = "${d}天"
                textSize = 12f
                setPadding(
                    UiHelper.dp(this@MainActivity, 11),
                    UiHelper.dp(this@MainActivity, 6),
                    UiHelper.dp(this@MainActivity, 11),
                    UiHelper.dp(this@MainActivity, 6)
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = UiHelper.dp(this@MainActivity, 6) }
                setOnClickListener {
                    selectedInterval = d
                    refreshScheduleUi()
                }
            }
            intervalQuickButtons.add(d to tv)
            intervalQuickRow.addView(tv)
        }
        val intervalQuickScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        intervalQuickScroll.addView(intervalQuickRow)
        intervalSection.addView(intervalQuickScroll)

        val intervalStepper = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiHelper.dp(this@MainActivity, 8) }
        }
        val intervalMinus = createStepperButton(p, "−") {
            selectedInterval = (selectedInterval - 1).coerceAtLeast(2)
            refreshScheduleUi()
        }
        val intervalPlus = createStepperButton(p, "+") {
            selectedInterval = (selectedInterval + 1).coerceAtMost(365)
            refreshScheduleUi()
        }
        intervalStepper.addView(intervalMinus)
        intervalStepper.addView(intervalValueText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        intervalStepper.addView(intervalPlus)
        intervalSection.addView(intervalStepper)
        container.addView(intervalSection)

        // 每月指定日期調整區
        val monthlyQuickRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((d, label) in listOf(1 to "1 號", 15 to "15 號", 28 to "28 號", 31 to "月底(31)")) {
            val tv = TextView(this).apply {
                text = label
                textSize = 12f
                setPadding(
                    UiHelper.dp(this@MainActivity, 11),
                    UiHelper.dp(this@MainActivity, 6),
                    UiHelper.dp(this@MainActivity, 11),
                    UiHelper.dp(this@MainActivity, 6)
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = UiHelper.dp(this@MainActivity, 6) }
                setOnClickListener {
                    selectedMonthlyDay = d
                    refreshScheduleUi()
                }
            }
            monthlyQuickButtons.add(d to tv)
            monthlyQuickRow.addView(tv)
        }
        val monthlyQuickScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        monthlyQuickScroll.addView(monthlyQuickRow)
        monthlySection.addView(monthlyQuickScroll)

        val monthlyStepper = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiHelper.dp(this@MainActivity, 8) }
        }
        val monthlyMinus = createStepperButton(p, "−") {
            selectedMonthlyDay = (selectedMonthlyDay - 1).coerceAtLeast(1)
            refreshScheduleUi()
        }
        val monthlyPlus = createStepperButton(p, "+") {
            selectedMonthlyDay = (selectedMonthlyDay + 1).coerceAtMost(31)
            refreshScheduleUi()
        }
        monthlyStepper.addView(monthlyMinus)
        monthlyStepper.addView(monthlyValueText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        monthlyStepper.addView(monthlyPlus)
        monthlySection.addView(monthlyStepper)
        monthlySection.addView(TextView(this).apply {
            text = "若當月沒有該日期（例如 2 月 31 號），將自動調整至當月最後一天"
            textSize = 11f
            setTextColor(p.textMuted)
            setPadding(0, UiHelper.dp(this@MainActivity, 6), 0, 0)
        })
        container.addView(monthlySection)

        container.addView(previewText)
        refreshScheduleUi()
        timePicker.setOnTimeChangedListener { _, _, _ -> refreshScheduleUi() }

        // 重響間隔區
        container.addView(spacer(14))
        container.addView(TextView(this).apply {
            text = "此鬧鐘重響間隔"
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p.textSecondary)
        })
        container.addView(spacer(8))

        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chipViews = mutableListOf<Pair<Int, TextView>>()
        fun refreshSnoozeChips() {
            for ((sec, tv) in chipViews) {
                val active = sec == selectedSnooze
                tv.setTextColor(if (active) p.accent else p.textSecondary)
                tv.typeface = Typeface.create(Typeface.DEFAULT, if (active) Typeface.BOLD else Typeface.NORMAL)
                tv.background = UiHelper.roundedBg(
                    this@MainActivity,
                    if (active) p.accentSoft else p.cardElevated,
                    999f,
                    if (active) p.accent else null
                )
            }
        }
        for (sec in AlarmStore.SNOOZE_OPTIONS) {
            val tv = TextView(this).apply {
                text = AlarmScheduler.formatSnoozeChip(sec)
                textSize = 12f
                setPadding(
                    UiHelper.dp(this@MainActivity, 12),
                    UiHelper.dp(this@MainActivity, 7),
                    UiHelper.dp(this@MainActivity, 12),
                    UiHelper.dp(this@MainActivity, 7)
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = UiHelper.dp(this@MainActivity, 6) }
                setOnClickListener {
                    selectedSnooze = sec
                    refreshSnoozeChips()
                }
            }
            chipViews.add(sec to tv)
            chipRow.addView(tv)
        }
        refreshSnoozeChips()

        val hScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        hScroll.addView(chipRow)
        container.addView(hScroll)

        dialogScroll.addView(
            container,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val dialogTheme = if (isDark) {
            android.R.style.Theme_Material_Dialog_Alert
        } else {
            android.R.style.Theme_Material_Light_Dialog_Alert
        }

        AlertDialog.Builder(this, dialogTheme)
            .setTitle(if (existing == null) "新增鬧鐘" else "編輯鬧鐘")
            .setView(dialogScroll)
            .setNegativeButton("取消", null)
            .setPositiveButton("儲存") { _, _ ->
                if (!hasNotificationPermission()) {
                    requestNotificationPermissionIfNeeded()
                }
                val finalType = if (selectedType == RepeatType.WEEKLY && selectedMask == 0) {
                    RepeatType.ONCE
                } else {
                    selectedType
                }
                val finalAnchor = if (finalType == RepeatType.INTERVAL) {
                    resolveAnchorForInterval()
                } else {
                    ""
                }
                val label = labelInput.text.toString().trim().ifEmpty { "鬧鐘" }
                val id = existing?.id ?: AlarmStore.nextAlarmId(this)
                val item = AlarmItem(
                    id = id,
                    hour = timePicker.hour,
                    minute = timePicker.minute,
                    label = label,
                    snoozeSeconds = selectedSnooze,
                    enabled = true,
                    repeatType = finalType,
                    repeatDaysMask = if (finalType == RepeatType.WEEKLY) selectedMask else 0,
                    intervalDays = selectedInterval,
                    anchorDate = finalAnchor,
                    monthlyDay = selectedMonthlyDay
                )
                AlarmStore.upsertAlarm(this, item)
                AlarmScheduler.scheduleAlarm(this, item)
                Toast.makeText(
                    this,
                    "已設定 ${AlarmScheduler.formatTime(item.hour, item.minute)}（${AlarmScheduler.formatRepeatSummary(item)} · ${AlarmScheduler.formatNextHint(item)}）",
                    Toast.LENGTH_SHORT
                ).show()
                renderAll()
            }
            .show()
    }

    private fun createStepperButton(p: ThemePalette, symbol: String, onClick: () -> Unit): TextView {
        val size = UiHelper.dp(this, 38)
        return TextView(this).apply {
            text = symbol
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p.textPrimary)
            gravity = Gravity.CENTER
            background = UiHelper.rippleBg(this@MainActivity, p.cardElevated, 10f, p.ripple, p.border)
            layoutParams = LinearLayout.LayoutParams(size, size)
            setOnClickListener { onClick() }
        }
    }

    private fun triggerImmediateTest() {
        val snooze = AlarmStore.getDefaultSnoozeSeconds(this)
        val label = "快速測試鬧鐘"
        AlarmStore.clearSnooze(this)
        AlarmService.start(
            context = this,
            alarmId = AlarmStore.TEST_ALARM_ID,
            label = label,
            snoozeSeconds = snooze,
            snoozeCount = 0,
            isTest = true
        )
        openAlarmActivity(
            RingingState(
                isRinging = true,
                alarmId = AlarmStore.TEST_ALARM_ID,
                label = label,
                snoozeSeconds = snooze,
                snoozeCount = 0,
                isTest = true
            )
        )
    }

    private fun scheduleLockScreenTest() {
        if (!hasNotificationPermission()) {
            requestNotificationPermissionIfNeeded()
            Toast.makeText(this, "請先允許通知權限", Toast.LENGTH_SHORT).show()
            return
        }
        if (!hasExactAlarmPermission()) {
            Toast.makeText(this, "請先允許「精準鬧鐘」權限", Toast.LENGTH_SHORT).show()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                openAppSettingsFallback(
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                        data = Uri.parse("package:$packageName")
                    }
                )
            }
            return
        }
        val snooze = AlarmStore.getDefaultSnoozeSeconds(this)
        AlarmScheduler.scheduleDelayed(
            context = this,
            delaySeconds = 5,
            alarmId = AlarmStore.TEST_ALARM_ID,
            label = "鎖屏彈出測試",
            snoozeSeconds = snooze,
            snoozeCount = 0,
            isTest = true
        )
        Toast.makeText(this, "5 秒後響起，請立刻按電源鍵鎖定螢幕測試", Toast.LENGTH_LONG).show()
        renderAll()
    }

    private fun openAlarmActivity(state: RingingState) {
        startActivity(
            Intent(this, AlarmActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(AlarmService.EXTRA_ALARM_ID, state.alarmId)
                putExtra(AlarmService.EXTRA_LABEL, state.label)
                putExtra(AlarmService.EXTRA_SNOOZE_SECONDS, state.snoozeSeconds)
                putExtra(AlarmService.EXTRA_SNOOZE_COUNT, state.snoozeCount)
                putExtra(AlarmService.EXTRA_IS_TEST, state.isTest)
            }
        )
    }

    private fun updateClockAndCountdown() {
        val now = Date()
        clockTextView?.text = SimpleDateFormat("HH:mm:ss", Locale.US).format(now)
        dateTextView?.text = SimpleDateFormat("yyyy年M月d日 EEEE", Locale.TRADITIONAL_CHINESE).format(now)

        val snooze = AlarmStore.getSnoozeState(this)
        val banner = snoozeBannerCard ?: return
        if (snooze == null) {
            banner.visibility = View.GONE
            return
        }
        val remaining = snooze.targetMillis - System.currentTimeMillis()
        if (remaining <= 0L) {
            banner.visibility = View.GONE
            return
        }
        banner.visibility = View.VISIBLE
        val prefix = if (snooze.isTest && snooze.snoozeCount == 0) {
            "鎖屏測試倒數（請先鎖定螢幕）"
        } else {
            "${snooze.label} · 重響倒數中"
        }
        snoozeBannerTitle?.text = prefix
        snoozeCountdownText?.text = AlarmScheduler.formatCountdown(remaining)
    }

    private fun spacer(heightDp: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            UiHelper.dp(this@MainActivity, heightDp)
        )
    }
}