package com.miskatul.blockon

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class BlockActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var timerText: TextView
    private lateinit var parachuteBtn: TextView

    private val ticker = object : Runnable {
        override fun run() {
            if (!Prefs.isBlocking(this@BlockActivity)) { finish(); return }
            timerText.text = Ui.fmtDuration(Prefs.remainingMs(this@BlockActivity))
            parachuteBtn.text = "🪂 Parachute (${Prefs.parachutes(this@BlockActivity)})"
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Ui.BG)
            val pad = Ui.dp(this@BlockActivity, 28)
            setPadding(pad, pad, pad, pad)
        }
        root.addView(Ui.text(this, "BlockOn", 20f, Ui.ORANGE, bold = true).apply { gravity = Gravity.CENTER })
        root.addView(Ui.spacer(this, 8))
        root.addView(Ui.text(this, "Break your addiction", 15f, Ui.MUTED).apply { gravity = Gravity.CENTER })
        root.addView(Ui.spacer(this, 36))
        timerText = TextView(this).apply {
            textSize = 64f
            setTextColor(Ui.CREAM)
            typeface = Typeface.MONOSPACE
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        root.addView(timerText)
        root.addView(Ui.spacer(this, 12))
        root.addView(Ui.text(this, "Blocked. Stay focused.", 16f, Ui.MUTED).apply { gravity = Gravity.CENTER })
        root.addView(Ui.spacer(this, 44))

        val homeBtn = Ui.pillButton(this, "Go Home", filled = true) {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { startActivity(home) } catch (_: Exception) { }
        }
        root.addView(homeBtn)
        root.addView(Ui.spacer(this, 14))

        parachuteBtn = Ui.pillButton(this, "🪂 Parachute", filled = false) {
            if (Prefs.useParachute(this)) {
                Toast.makeText(this, "Session ended", Toast.LENGTH_SHORT).show()
                finish()
            } else {
                Toast.makeText(this, "No parachute left", Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(parachuteBtn)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Stay blocked: back goes home, not into the blocked app.
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { startActivity(home) } catch (_: Exception) { }
    }
}
