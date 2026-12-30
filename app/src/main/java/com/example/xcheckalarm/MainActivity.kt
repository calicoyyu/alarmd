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

        // 1. 頂部列（標題 + 深淺色切換 + 右上角「立即試響」）
        content.addView(buildHeader(p))
        content.addView(spacer(14))

        // 2. 權限狀態提醒卡片（若權限齊全會自動隱藏）
        val permCard = buildPermissionBanner(p)
        if (permCard != null) {
            content.addView(permCard)
            content.addView(spacer(12))
        }

        // 3. 若鬧鐘正在響起，顯示快速回到響鈴畫面橫幅
        val ringState = AlarmStore.getRingingState(this)
        if (ringState.isRinging) {
            content.addView(buildRingingBanner(p, ringState))
            content.addView(spacer(12))
        }

        // 4. 重響／鎖屏測試倒數卡片
        snoozeBannerCard = buildSnoozeBanner(p)
        content.addView(snoozeBannerCard)

        // 5. 即時數位時鐘卡片
        content.addView(buildClockCard(p))
        content.addView(spacer(14))

        // 6. 預設重響間隔與鎖屏測試卡片
        content.addView(buildSnoozeSelectorCard(p))
        content.addView(spacer(18))

        // 7. 鬧鐘清單標題 + 新增按鈕
        content.addView(buildAlarmListHeader(p))
        content.addView(spacer(10))

        // 8. 鬧鐘列表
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

        // 9. 電池最佳化提示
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

        val btns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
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

        val hScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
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
            text = "點右上角「+ 新增鬧鐘」，或先按「立即試響」體驗 ✕ / ✓"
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
        val timeText = TextView(this).apply {
            text = AlarmScheduler.formatTime(item.hour, item.minute)
            textSize = 32f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            fontFeatureSettings = "tnum"
            setTextColor(p.textPrimary)
        }
        val metaText = TextView(this).apply {
            val snoozeText = AlarmScheduler.formatSnoozeDuration(item.snoozeSeconds)
            val next = if (item.enabled) " · ${AlarmScheduler.formatNextHint(item.hour, item.minute)}" else " · 已停用"
            text = "${item.label} · 重響 $snoozeText$next"
            textSize = 12f
            setTextColor(p.textSecondary)
        }
        left.addView(timeText)
        left.addView(metaText)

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

    private fun showAlarmEditorDialog(existing: AlarmItem?) {
        val isDark = AlarmStore.isDarkMode(this)
        val p = ThemePalette.of(isDark)
        val cal = Calendar.getInstance().apply { add(Calendar.MINUTE, 1) }

        var selectedSnooze = existing?.snoozeSeconds ?: AlarmStore.getDefaultSnoozeSeconds(this)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = UiHelper.dp(this@MainActivity, 20)
            setPadding(pad, UiHelper.dp(this@MainActivity, 12), pad, UiHelper.dp(this@MainActivity, 4))
        }

        val timePicker = TimePicker(this).apply {
            setIs24HourView(true)
            hour = existing?.hour ?: cal.get(Calendar.HOUR_OF_DAY)
            minute = existing?.minute ?: cal.get(Calendar.MINUTE)
        }
        container.addView(timePicker)

        val labelInput = EditText(this).apply {
            hint = "標籤（選填，例如：起床）"
            inputType = InputType.TYPE_CLASS_TEXT
            setText(existing?.label ?: "")
            setTextColor(p.textPrimary)
            setHintTextColor(p.textMuted)
        }
        container.addView(spacer(10))
        container.addView(labelInput)
        container.addView(spacer(12))

        container.addView(TextView(this).apply {
            text = "此鬧鐘重響間隔"
            textSize = 13f
            setTextColor(p.textSecondary)
        })
        container.addView(spacer(8))

        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chipViews = mutableListOf<Pair<Int, TextView>>()
        fun refreshChips() {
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
                    refreshChips()
                }
            }
            chipViews.add(sec to tv)
            chipRow.addView(tv)
        }
        refreshChips()

        val hScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        hScroll.addView(chipRow)
        container.addView(hScroll)

        val dialogTheme = if (isDark) {
            android.R.style.Theme_Material_Dialog_Alert
        } else {
            android.R.style.Theme_Material_Light_Dialog_Alert
        }

        AlertDialog.Builder(this, dialogTheme)
            .setTitle(if (existing == null) "新增鬧鐘" else "編輯鬧鐘")
            .setView(container)
            .setNegativeButton("取消", null)
            .setPositiveButton("儲存") { _, _ ->
                if (!hasNotificationPermission()) {
                    requestNotificationPermissionIfNeeded()
                }
                val label = labelInput.text.toString().trim().ifEmpty { "鬧鐘" }
                val id = existing?.id ?: AlarmStore.nextAlarmId(this)
                val item = AlarmItem(
                    id = id,
                    hour = timePicker.hour,
                    minute = timePicker.minute,
                    label = label,
                    snoozeSeconds = selectedSnooze,
                    enabled = true
                )
                AlarmStore.upsertAlarm(this, item)
                AlarmScheduler.scheduleAlarm(this, item)
                Toast.makeText(
                    this,
                    "已設定 ${AlarmScheduler.formatTime(item.hour, item.minute)}（${AlarmScheduler.formatNextHint(item.hour, item.minute)}）",
                    Toast.LENGTH_SHORT
                ).show()
                renderAll()
            }
            .show()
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