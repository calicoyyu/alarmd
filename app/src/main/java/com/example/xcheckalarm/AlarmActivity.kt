package com.example.xcheckalarm

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AlarmActivity : Activity() {

    private var alarmId = AlarmStore.TEST_ALARM_ID
    private var alarmLabel = "鬧鐘"
    private var snoozeSeconds = 5
    private var snoozeCount = 0
    private var isTest = false
    private var actionHandled = false

    private val handler = Handler(Looper.getMainLooper())
    private var pulseSet: AnimatorSet? = null
    private var receiverRegistered = false

    private var clockText: TextView? = null
    private var dateText: TextView? = null

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!AlarmStore.getRingingState(context).isRinging) {
                finish()
            }
        }
    }

    private val clockTick = object : Runnable {
        override fun run() {
            val now = Date()
            clockText?.text = SimpleDateFormat("HH:mm", Locale.US).format(now)
            dateText?.text = SimpleDateFormat("M月d日 EEEE", Locale.TRADITIONAL_CHINESE).format(now)
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 讓畫面直接顯示在鎖定螢幕上並自動點亮螢幕
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        loadStateFromIntent(intent)
        if (!AlarmStore.getRingingState(this).isRinging) {
            finish()
            return
        }

        buildUi()

        ContextCompat.registerReceiver(
            this,
            stateReceiver,
            IntentFilter(AlarmService.ACTION_ALARM_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        actionHandled = false
        loadStateFromIntent(intent)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        if (!AlarmStore.getRingingState(this).isRinging) {
            finish()
            return
        }
        handler.removeCallbacks(clockTick)
        handler.post(clockTick)
    }

    override fun onPause() {
        handler.removeCallbacks(clockTick)
        super.onPause()
    }

    override fun onDestroy() {
        pulseSet?.cancel()
        handler.removeCallbacks(clockTick)
        if (receiverRegistered) {
            try {
                unregisterReceiver(stateReceiver)
            } catch (_: Exception) {
            }
            receiverRegistered = false
        }
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        Toast.makeText(this, "請按 ✕ 重響或 ✓ 確認關閉", Toast.LENGTH_SHORT).show()
    }

    private fun loadStateFromIntent(intent: Intent?) {
        val saved = AlarmStore.getRingingState(this)
        if (intent != null && intent.hasExtra(AlarmService.EXTRA_SNOOZE_SECONDS)) {
            alarmId = intent.getIntExtra(AlarmService.EXTRA_ALARM_ID, saved.alarmId)
            alarmLabel = intent.getStringExtra(AlarmService.EXTRA_LABEL) ?: saved.label
            snoozeSeconds = intent.getIntExtra(AlarmService.EXTRA_SNOOZE_SECONDS, saved.snoozeSeconds)
            snoozeCount = intent.getIntExtra(AlarmService.EXTRA_SNOOZE_COUNT, saved.snoozeCount)
            isTest = intent.getBooleanExtra(AlarmService.EXTRA_IS_TEST, saved.isTest)
        } else {
            alarmId = saved.alarmId
            alarmLabel = saved.label
            snoozeSeconds = saved.snoozeSeconds
            snoozeCount = saved.snoozeCount
            isTest = saved.isTest
        }
    }

    private fun buildUi() {
        pulseSet?.cancel()
        val palette = ThemePalette.of(AlarmStore.isDarkMode(this))

        @Suppress("DEPRECATION")
        window.statusBarColor = palette.bg
        @Suppress("DEPRECATION")
        window.navigationBarColor = palette.bg
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !palette.isDark
            isAppearanceLightNavigationBars = !palette.isDark
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(palette.bg)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(
                bars.left + UiHelper.dp(this, 24),
                bars.top + UiHelper.dp(this, 36),
                bars.right + UiHelper.dp(this, 24),
                bars.bottom + UiHelper.dp(this, 44)
            )
            insets
        }

        val badgeText = if (snoozeCount > 0) "重響第 $snoozeCount 次" else "鬧鐘響起"
        val badge = TextView(this).apply {
            text = badgeText
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(palette.snooze)
            background = UiHelper.roundedBg(this@AlarmActivity, palette.snoozeSoft, 999f)
            setPadding(
                UiHelper.dp(this@AlarmActivity, 16),
                UiHelper.dp(this@AlarmActivity, 7),
                UiHelper.dp(this@AlarmActivity, 16),
                UiHelper.dp(this@AlarmActivity, 7)
            )
        }
        root.addView(badge, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        // 中間呼吸光暈 + 時鐘區
        val centerArea = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        val ringOuter = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(palette.snoozeSoft)
            }
        }
        val ringInner = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(palette.card)
                setStroke(UiHelper.dp(this@AlarmActivity, 1), palette.border)
            }
        }
        val outerSize = UiHelper.dp(this, 252)
        val innerSize = UiHelper.dp(this, 212)
        centerArea.addView(ringOuter, FrameLayout.LayoutParams(outerSize, outerSize, Gravity.CENTER))
        centerArea.addView(ringInner, FrameLayout.LayoutParams(innerSize, innerSize, Gravity.CENTER))

        val clockBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val now = Date()
        clockText = TextView(this).apply {
            text = SimpleDateFormat("HH:mm", Locale.US).format(now)
            textSize = 58f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            fontFeatureSettings = "tnum"
            setTextColor(palette.textPrimary)
            gravity = Gravity.CENTER
        }
        dateText = TextView(this).apply {
            text = SimpleDateFormat("M月d日 EEEE", Locale.TRADITIONAL_CHINESE).format(now)
            textSize = 14f
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
            setPadding(0, UiHelper.dp(this@AlarmActivity, 4), 0, 0)
        }
        clockBox.addView(clockText)
        clockBox.addView(dateText)
        centerArea.addView(
            clockBox,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        val centerWrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        centerWrapper.addView(centerArea, LinearLayout.LayoutParams(outerSize, outerSize))

        val labelView = TextView(this).apply {
            text = alarmLabel
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(palette.textPrimary)
            gravity = Gravity.CENTER
            setPadding(0, UiHelper.dp(this@AlarmActivity, 28), 0, UiHelper.dp(this@AlarmActivity, 8))
        }
        val hintText = AlarmScheduler.formatSnoozeDuration(snoozeSeconds)
        val hintView = TextView(this).apply {
            text = "按 ✕ 將於 $hintText 後再響，按 ✓ 確認關閉"
            textSize = 14f
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
        }
        centerWrapper.addView(labelView)
        centerWrapper.addView(hintView)

        root.addView(
            centerWrapper,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        // 底部雙大按鈕：✕（重響） / ✓（確認關閉）
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val snoozeCol = createActionCircle(
            symbol = "✕",
            caption = "重響 · $hintText",
            circleColor = palette.snooze,
            captionColor = palette.textPrimary,
            rippleColor = Color.parseColor("#40FFFFFF")
        ) {
            if (actionHandled) return@createActionCircle
            actionHandled = true
            sendBroadcast(
                Intent(this, AlarmActionReceiver::class.java).apply {
                    action = AlarmActionReceiver.ACTION_SNOOZE
                    putExtra(AlarmService.EXTRA_ALARM_ID, alarmId)
                    putExtra(AlarmService.EXTRA_LABEL, alarmLabel)
                    putExtra(AlarmService.EXTRA_SNOOZE_SECONDS, snoozeSeconds)
                    putExtra(AlarmService.EXTRA_SNOOZE_COUNT, snoozeCount)
                    putExtra(AlarmService.EXTRA_IS_TEST, isTest)
                }
            )
            finish()
        }

        val dismissCol = createActionCircle(
            symbol = "✓",
            caption = "確認關閉",
            circleColor = palette.confirm,
            captionColor = palette.textPrimary,
            rippleColor = Color.parseColor("#40FFFFFF")
        ) {
            if (actionHandled) return@createActionCircle
            actionHandled = true
            sendBroadcast(
                Intent(this, AlarmActionReceiver::class.java).apply {
                    action = AlarmActionReceiver.ACTION_DISMISS
                    putExtra(AlarmService.EXTRA_ALARM_ID, alarmId)
                    putExtra(AlarmService.EXTRA_IS_TEST, isTest)
                }
            )
            finish()
        }

        actionRow.addView(snoozeCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        actionRow.addView(dismissCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        root.addView(
            actionRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        setContentView(root)
        startPulse(ringOuter)
    }

    private fun createActionCircle(
        symbol: String,
        caption: String,
        circleColor: Int,
        captionColor: Int,
        rippleColor: Int,
        onClick: () -> Unit
    ): LinearLayout {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val size = UiHelper.dp(this, 96)
        val btn = TextView(this).apply {
            text = symbol
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = UiHelper.rippleBg(this@AlarmActivity, circleColor, 999f, rippleColor)
            elevation = UiHelper.dpF(this@AlarmActivity, 6f)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val label = TextView(this).apply {
            text = caption
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(captionColor)
            gravity = Gravity.CENTER
            setPadding(0, UiHelper.dp(this@AlarmActivity, 14), 0, 0)
        }
        col.addView(btn, LinearLayout.LayoutParams(size, size))
        col.addView(label)
        return col
    }

    private fun startPulse(target: View) {
        val sx = ObjectAnimator.ofFloat(target, View.SCALE_X, 0.94f, 1.16f).apply {
            duration = 1200L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
        }
        val sy = ObjectAnimator.ofFloat(target, View.SCALE_Y, 0.94f, 1.16f).apply {
            duration = 1200L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
        }
        val alpha = ObjectAnimator.ofFloat(target, View.ALPHA, 0.95f, 0.35f).apply {
            duration = 1200L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
        }
        pulseSet = AnimatorSet().apply {
            interpolator = AccelerateDecelerateInterpolator()
            playTogether(sx, sy, alpha)
            start()
        }
    }
}