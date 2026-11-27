package com.bedtimeguardian.core.block.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.max

class OverlayUnavailableException(cause: Throwable? = null) :
    IllegalStateException("lock overlay could not be attached", cause)

data class OverlayParams(
    val appLabel: String,
    val attemptCount: Int,
    val unlockAtMillis: Long,
    val showExitCountdown: Boolean,
    val degradedText: String?,
    val vibrate: Boolean,
    val lowBattery: Boolean,
)

/**
 * 全屏锁定页（TYPE_APPLICATION_OVERLAY）。不启动 Activity，避免后台启动限制。
 * 唯一出口：返回桌面（含“返回键 = 返回桌面”）。受管应用没有放行通道。
 */
class LockOverlayController(
    private val context: Context,
    /** 用户主动选择“返回桌面”时的回调，用于抑制覆盖层自动重挂。 */
    private val onHomeRequested: () -> Unit = {},
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density

    @Volatile
    private var root: FrameLayout? = null
    private var countdownView: TextView? = null
    private var attemptView: TextView? = null
    private var phraseView: TextView? = null
    private var exitView: TextView? = null
    private var unlockAtMillis: Long = 0L
    private var phraseIndex = 0
    private var exitRunnable: Runnable? = null

    val isShowing: Boolean
        get() = root?.isAttachedToWindow == true

    suspend fun show(params: OverlayParams) = withContext(Dispatchers.Main) {
        attach(params)
    }

    suspend fun hide() = withContext(Dispatchers.Main) {
        detach()
    }

    /** 主线程同步移除覆盖层；供 Service.onDestroy 这类不能等待协程的场景使用。 */
    fun hideNow() {
        detach()
    }

    private fun attach(params: OverlayParams) {
        detach()
        unlockAtMillis = params.unlockAtMillis

        val container = FrameLayout(context).apply {
            background = linearGradient(
                intArrayOf(BG_TOP, BG_MID, BG_BOTTOM),
                GradientDrawable.Orientation.TOP_BOTTOM,
            )
            isFocusableInTouchMode = true
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    goHome()
                    true
                } else {
                    false
                }
            }
        }

        addGlow(container, sizeDp = 460, xDp = -140, yDp = -120, color = GLOW_BLUE)
        addGlow(container, sizeDp = 420, xDp = 150, yDp = 380, color = GLOW_VIOLET)

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(72), dp(28), dp(24))
        }
        container.addView(
            column,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )

        exitView = chip("", ACCENT_SOFT, accentChipBackground()).apply {
            visibility = View.GONE
            layoutParams = columnParams(topMarginDp = 0)
        }
        column.addView(exitView)

        params.degradedText?.let { banner ->
            column.addView(
                chip(banner, WARN, warnChipBackground()).apply {
                    layoutParams = columnParams(topMarginDp = 10)
                },
            )
        }

        column.addView(
            Space(context),
            LinearLayout.LayoutParams(1, 0, 1f),
        )

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(CARD_BG, radiusDp = 30, strokeColor = CARD_STROKE)
            setPadding(dp(26), dp(30), dp(26), dp(30))
            layoutParams = columnParams()
        }
        column.addView(card)

        card.addView(
            chip("已锁定", ACCENT_SOFT, accentChipBackground()).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            },
        )

        card.addView(
            TextView(context).apply {
                text = params.appLabel
                textSize = 30f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(TEXT)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(18), 0, 0)
            },
        )

        countdownView = TextView(context).apply {
            textSize = 58f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setTextColor(TEXT)
            gravity = Gravity.CENTER
            letterSpacing = 0.04f
            setPadding(0, dp(10), 0, 0)
        }
        card.addView(countdownView)

        card.addView(
            TextView(context).apply {
                text = "距解锁"
                textSize = 13f
                setTextColor(MUTED)
                gravity = Gravity.CENTER
                letterSpacing = 0.15f
                setPadding(0, dp(2), 0, 0)
            },
        )

        attemptView = TextView(context).apply {
            text = "第 ${params.attemptCount} 次冲关"
            textSize = 12f
            setTextColor(MUTED)
            gravity = Gravity.CENTER
            letterSpacing = 0.08f
            background = rounded(PILL_BG, radiusDp = 999)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            layoutParams = columnParams(topMarginDp = 14)
        }
        card.addView(attemptView)

        phraseView = TextView(context).apply {
            text = PHRASES[0]
            textSize = 14f
            setTextColor(MUTED)
            gravity = Gravity.CENTER
            setLineSpacing(dp(6).toFloat(), 1f)
            setPadding(0, dp(20), 0, 0)
        }
        card.addView(phraseView)

        column.addView(
            Space(context),
            LinearLayout.LayoutParams(1, 0, 1f),
        )

        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = columnParams(topMarginDp = 8)
        }
        column.addView(buttons)

        buttons.addView(actionView("返回桌面", filled = true) { goHome() })

        root = container
        try {
            val paramsLayout = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    // 荣耀等瀑布屏机型：ALWAYS 才能覆盖左右曲面/挖孔区域，避免露出下层应用。
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            windowManager?.addView(container, paramsLayout)
            container.requestFocus()
        } catch (t: Throwable) {
            root = null
            throw OverlayUnavailableException(t)
        }

        handler.post(ticker)
        if (params.showExitCountdown) startExitCountdown()
        if (params.vibrate && !params.lowBattery) vibrateOnce()
    }

    private val ticker = object : Runnable {
        override fun run() {
            val remaining = max(0L, unlockAtMillis - System.currentTimeMillis())
            val totalSeconds = remaining / 1000
            countdownView?.text = String.format(
                Locale.CHINA,
                "%02d:%02d:%02d",
                totalSeconds / 3600,
                (totalSeconds % 3600) / 60,
                totalSeconds % 60,
            )
            phraseIndex = (phraseIndex + 1) % PHRASES.size
            phraseView?.text = PHRASES[phraseIndex]
            handler.postDelayed(this, 2_000L)
        }
    }

    private fun startExitCountdown() {
        var remaining = 5
        val runnable = object : Runnable {
            override fun run() {
                remaining -= 1
                if (remaining <= 0) {
                    goHome()
                } else {
                    exitView?.apply {
                        visibility = View.VISIBLE
                        text = "$remaining 秒后返回桌面"
                    }
                    handler.postDelayed(this, 1_000L)
                }
            }
        }
        exitView?.apply {
            visibility = View.VISIBLE
            text = "5 秒后返回桌面"
        }
        exitRunnable = runnable
        handler.postDelayed(runnable, 1_000L)
    }

    private fun actionView(label: String, filled: Boolean, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            textSize = 17f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(24), dp(17), dp(24), dp(17))
            if (filled) {
                setTextColor(Color.WHITE)
                background = linearGradient(
                    intArrayOf(BUTTON_START, BUTTON_END),
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    radiusDp = 999,
                )
            } else {
                setTextColor(SECONDARY_TEXT)
                background = rounded(SECONDARY_BG, radiusDp = 999, strokeColor = SECONDARY_STROKE)
            }
            isClickable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
        }

    private fun chip(label: String, textColor: Int, backgroundDrawable: GradientDrawable): TextView =
        TextView(context).apply {
            text = label
            textSize = 12f
            setTextColor(textColor)
            gravity = Gravity.CENTER
            letterSpacing = 0.08f
            background = backgroundDrawable
            setPadding(dp(14), dp(7), dp(14), dp(7))
        }

    private fun addGlow(container: FrameLayout, sizeDp: Int, xDp: Int, yDp: Int, color: Int) {
        val size = dp(sizeDp)
        val glow = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = size / 2f
                colors = intArrayOf(color, Color.TRANSPARENT)
            }
        }
        container.addView(
            glow,
            FrameLayout.LayoutParams(size, size).apply {
                leftMargin = dp(xDp)
                topMargin = dp(yDp)
            },
        )
    }

    private fun columnParams(topMarginDp: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(topMarginDp) }

    private fun rounded(color: Int, radiusDp: Int, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeColor != null) setStroke(dp(1), strokeColor)
        }

    private fun linearGradient(
        colors: IntArray,
        orientation: GradientDrawable.Orientation,
        radiusDp: Int = 0,
    ): GradientDrawable = GradientDrawable(orientation, colors).apply {
        shape = GradientDrawable.RECTANGLE
        if (radiusDp > 0) cornerRadius = dp(radiusDp).toFloat()
    }

    private fun accentChipBackground(): GradientDrawable =
        rounded(ACCENT_CHIP_BG, radiusDp = 999, strokeColor = ACCENT_CHIP_STROKE)

    private fun warnChipBackground(): GradientDrawable = rounded(WARN_BG, radiusDp = 14)

    private fun dp(value: Int): Int = (value * density).toInt()

    private fun goHome() {
        onHomeRequested()
        AccessibilityHome.goHome(context)
        detach()
    }

    private fun detach() {
        handler.removeCallbacks(ticker)
        exitRunnable?.let { handler.removeCallbacks(it) }
        exitRunnable = null
        countdownView = null
        attemptView = null
        phraseView = null
        exitView = null
        root?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        root = null
    }

    private fun vibrateOnce() {
        // 震动是可选效果，任何异常都不能影响锁定页本身。
        runCatching {
            val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(40L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(40L)
            }
        }
    }

    companion object {
        private val BG_TOP = 0xFF0D1124.toInt()
        private val BG_MID = 0xFF171235.toInt()
        private val BG_BOTTOM = 0xFF231540.toInt()
        private val GLOW_BLUE = 0x335B7CFF
        private val GLOW_VIOLET = 0x2A9A6BFF

        private val CARD_BG = 0x14FFFFFF
        private val CARD_STROKE = 0x2EFFFFFF
        private val TEXT = 0xFFF3F5FF.toInt()
        private val MUTED = 0xFFB7BDD6.toInt()
        private val ACCENT_SOFT = 0xFFC9D4FF.toInt()
        private val SECONDARY_TEXT = 0xFFD7DCF0.toInt()
        private val SECONDARY_BG = 0x14FFFFFF
        private val SECONDARY_STROKE = 0x33FFFFFF

        private val ACCENT_CHIP_BG = 0x2E7C9CFF
        private val ACCENT_CHIP_STROKE = 0x557C9CFF
        private val PILL_BG = 0x1FFFFFFF

        private val BUTTON_START = 0xFF6C8CF5.toInt()
        private val BUTTON_END = 0xFF9A6CF5.toInt()

        private val WARN = 0xFFFFD27A.toInt()
        private val WARN_BG = 0x33FFB74D

        private val PHRASES = listOf(
            "这不是惩罚，是你在清醒时为自己做的决定。",
            "现在的你不需要说服自己，只需要休息一下。",
            "结束后，你会感谢现在没有点开的自己。",
        )
    }
}
