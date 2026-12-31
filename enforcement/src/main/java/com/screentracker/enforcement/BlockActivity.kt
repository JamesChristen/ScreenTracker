package com.screentracker.enforcement

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.screentracker.enforcement.total.TotalLimit
import com.screentracker.policy.LimitStatus
import com.screentracker.policy.formatLimit
import com.screentracker.usage.ScreenTracker
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Full-screen "limit reached" page shown over a blocked app. For an app or group limit the only
 * way out is home; the total screen time limit can also be paused from here.
 */
class BlockActivity : Activity() {
    private val scope = MainScope()
    private var showingTotal = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        render()
        // Paused, here or from the notification: step aside and show the app underneath.
        scope.launch {
            ScreenTracker.get(this@BlockActivity).settings.totalLimitPausedUntilMs
                .first { showingTotal && it > System.currentTimeMillis() }
            finish()
        }
    }

    /** The page may still be open from an earlier block, so show what is blocked now. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        render()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun render() {
        val label = ScreenTracker.get(this).catalog.label(intent.getStringExtra(EXTRA_PACKAGE).orEmpty())
        val totalMinutes = intent.getIntExtra(EXTRA_TOTAL_MINUTES, 0)
        showingTotal = totalMinutes > 0
        val pad = (24 * resources.displayMetrics.density).toInt()

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
            addView(TextView(context).apply {
                text = "$label is paused"
                textSize = 26f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
            })
            addView(TextView(context).apply {
                text = if (showingTotal) {
                    "You've reached today's ${formatLimit(totalMinutes)} total screen time limit. It resets at your day start time."
                } else {
                    "You've reached today's limit. It resets at your day start time."
                }
                textSize = 16f
                gravity = Gravity.CENTER
                setPadding(0, pad / 2, 0, pad)
            })
            if (showingTotal) {
                button("Pause limit for 15 min") { pause { TotalLimit.pauseFor(applicationContext, 15) } }
                button("Pause limit for 1 hour") { pause { TotalLimit.pauseFor(applicationContext, 60) } }
                button("Turn off for today") { pause { TotalLimit.offForToday(applicationContext) } }
            }
            button("Go to home screen") { goHome() }
        })
    }

    private fun LinearLayout.button(label: String, onClick: () -> Unit) = addView(Button(context).apply {
        text = label
        setOnClickListener { onClick() }
    })

    /** The page closes itself once the pause is saved (see [onCreate]). */
    private fun pause(save: suspend () -> Unit) {
        scope.launch { save() }
    }

    @Deprecated("Back also goes home so the blocked app can't be reached.")
    override fun onBackPressed() = goHome()

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    companion object {
        private const val EXTRA_PACKAGE = "package"
        private const val EXTRA_TOTAL_MINUTES = "total_minutes"

        fun intent(context: Context, status: LimitStatus): Intent =
            Intent(context, BlockActivity::class.java)
                .putExtra(EXTRA_PACKAGE, status.packageName)
                .putExtra(EXTRA_TOTAL_MINUTES, if (status.isTotal) status.policy.dailyLimitMinutes ?: 0 else 0)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}
