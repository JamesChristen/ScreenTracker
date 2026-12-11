package com.screentracker.enforcement.winddown

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import com.screentracker.data.WindDownConfig

/**
 * A full-screen, touch-through window drawn by the accessibility service: a warm amber layer
 * under a translucent black layer. TYPE_ACCESSIBILITY_OVERLAY needs no extra permission, covers
 * the status and navigation bars, and (unlike ordinary overlays) does not block touches on
 * Android 12+.
 */
class ScreenFilterOverlay(private val service: AccessibilityService) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private var root: FrameLayout? = null
    private var warm: View? = null
    private var dim: View? = null

    val isShowing: Boolean get() = root != null

    fun show(config: WindDownConfig) {
        if (root == null) add()
        warm?.setBackgroundColor(withAlpha(WindDown.WARM_RGB, WindDown.warmAlpha(config)))
        dim?.setBackgroundColor(withAlpha(0x000000, WindDown.dimAlpha(config)))
    }

    fun hide() {
        val view = root ?: return
        root = null
        view.animate().alpha(0f).setDuration(FADE_MS).withEndAction {
            runCatching { wm.removeView(view) }
        }.start()
    }

    private fun add() {
        val ctx = service
        val frame = FrameLayout(ctx).apply { alpha = 0f }
        val w = View(ctx)
        val d = View(ctx)
        frame.addView(w, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        frame.addView(d, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        // Size to the whole physical display, bars and cutout included, whichever way it is turned.
        val (width, height) = realSize()
        val side = maxOf(width, height)
        val lp = WindowManager.LayoutParams(
            side, side,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
            title = "Screen Tracker wind-down"
        }
        wm.addView(frame, lp)
        frame.animate().alpha(1f).setDuration(FADE_MS).start()
        root = frame
        warm = w
        dim = d
    }

    private fun realSize(): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(m)
            m.widthPixels to m.heightPixels
        }

    private fun withAlpha(rgb: Int, alpha: Float): Int =
        Color.argb((alpha * 255).toInt().coerceIn(0, 255), (rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF)

    private companion object {
        const val FADE_MS = 600L
    }
}
