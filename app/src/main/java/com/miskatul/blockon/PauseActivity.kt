package com.miskatul.blockon

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.LinearLayout

/**
 * Pause delay before a chosen app opens (ScreenZen-style friction).
 * After the countdown the user can open the app or go back.
 * Notifications are never blocked or paused.
 */
class PauseActivity : Activity() {

    companion object { const val EXTRA_PKG = "pause_pkg" }

    private val handler = Handler(Looper.getMainLooper())
    private var pkg: String = ""
    private var secondsLeft = 5
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.applyTheme(this)
        pkg = intent?.getStringExtra(EXTRA_PKG) ?: ""
        secondsLeft = Prefs.pauseSeconds(this)
        buildUi()
        tickDown()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        pkg = intent?.getStringExtra(EXTRA_PKG) ?: pkg
        secondsLeft = Prefs.pauseSeconds(this)
        done = false
        buildUi()
        handler.removeCallbacksAndMessages(null)
        tickDown()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { goHome() }

    private fun tickDown() {
        if (secondsLeft <= 0) {
            done = true
            buildUi()
            return
        }
        handler.postDelayed({
            secondsLeft--
            if (!done) buildUi()
            tickDown()
        }, 1000)
    }

    private fun goHome() {
        try {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(home)
        } catch (_: Exception) { }
        finish()
    }

    private fun buildUi() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = Ui.deepSeaBackground(this@PauseActivity)
            val pad = Ui.dp(this@PauseActivity, 28)
            setPadding(pad, pad, pad, pad)
        }
        page.addView(Ui.text(this, "STAY FOCUSED", 13f, Ui.MUTED, bold = true).apply {
            gravity = Gravity.CENTER; letterSpacing = 0.18f
        })
        page.addView(Ui.spacer(this, 14))
        page.addView(Ui.text(
            this,
            if (done) "Still want to open ${Apps.label(this, pkg)}?"
            else "Do you really need ${Apps.label(this, pkg)} now?",
            24f, Ui.CREAM, bold = true
        ).apply { gravity = Gravity.CENTER })
        val motivation = Prefs.motivation(this)
        if (motivation.isNotEmpty()) {
            page.addView(Ui.spacer(this, 10))
            page.addView(Ui.text(this, motivation, 16f, Ui.PEACH, bold = true).apply {
                gravity = Gravity.CENTER
            })
        }
        page.addView(Ui.spacer(this, 30))
        if (!done) {
            page.addView(Ui.text(this, "$secondsLeft", 84f, Ui.CREAM, bold = true).apply {
                gravity = Gravity.CENTER
            })
        } else {
            page.addView(Ui.bigButton(this, "Open ${Apps.label(this, pkg)}") {
                Prefs.markPausePassed(this, pkg)
                Apps.launch(this, pkg)
                finish()
            })
            page.addView(Ui.pillButton(this, "Not now", filled = false) { goHome() })
        }
        setContentView(page)
    }
}
