package com.miskatul.blockon

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar

/**
 * Full lock screen. No pause, no end, no close button anywhere.
 * Ends only when the timer reaches 00:00. Bag apps can be opened;
 * Back stays here, Home / blocked apps are bounced back by Accessibility.
 * Also used for daily-limit blocks (countdown to midnight).
 */
class BlockActivity : Activity() {

    companion object {
        const val EXTRA_LIMIT_PKG = "limit_pkg"
        const val EXTRA_REASON = "reason"
        private val QUOTES = listOf(
            "Stay with it.",
            "Future you says thanks.",
            "One session at a time.",
            "Discipline is freedom.",
            "Your goal is closer than your phone.",
            "Boredom is where focus grows.",
            "You chose this. Keep it."
        )
    }

    private val handler = Handler(Looper.getMainLooper())
    private var limitPkg: String? = null
    private var reason: String? = null
    private var tree: TreeView? = null
    private var timerText: TextView? = null
    private var ring: RingView? = null
    private var shownWellDone = false

    private val ticker = object : Runnable {
        override fun run() {
            val events = Prefs.tick(this@BlockActivity)
            FocusService.handleEvents(this@BlockActivity, events)
            val blocking = Prefs.isBlocking(this@BlockActivity)
            val limitActive = limitPkg?.let { Prefs.limitReached(this@BlockActivity, it) } ?: false
            when {
                (reason == "reels" || reason == "website") && !blocking -> { /* stay until Go back */ }
                blocking -> updateCountdown(Prefs.remainingMs(this@BlockActivity), sessionFraction())
                limitActive -> updateCountdown(msToMidnight(), midnightFraction())
                Prefs.pendingWellDoneMin(this@BlockActivity) > 0 && !shownWellDone -> {
                    shownWellDone = true
                    showWellDone()
                    return
                }
                else -> { finish(); return }
            }
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        limitPkg = intent?.getStringExtra(EXTRA_LIMIT_PKG)
        reason = intent?.getStringExtra(EXTRA_REASON)
        Ui.applyTheme(this)
        buildLockUi()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        limitPkg = intent?.getStringExtra(EXTRA_LIMIT_PKG) ?: limitPkg
        reason = intent?.getStringExtra(EXTRA_REASON) ?: reason
        if (!shownWellDone) buildLockUi()
    }

    override fun onResume() {
        super.onResume()
        FocusService.startIfNeeded(this)
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // No way out with Back during a session / limit block.
        // Standalone Reels/website block: Back leaves.
        if (shownWellDone || ((reason == "reels" || reason == "website") &&
                !Prefs.isBlocking(this))) finish()
    }

    private fun sessionFraction(): Float {
        val until = Prefs.activeUntil(this)
        val since = Prefs.activeSince(this)
        val total = (until - since).coerceAtLeast(1)
        return (Prefs.remainingMs(this).toFloat() / total).coerceIn(0f, 1f)
    }

    private fun msToMidnight(): Long {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, 1)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return (cal.timeInMillis - System.currentTimeMillis()).coerceAtLeast(0)
    }

    private fun midnightFraction(): Float =
        (msToMidnight().toFloat() / (24 * 3600_000f)).coerceIn(0f, 1f)

    private fun updateCountdown(remainingMs: Long, fraction: Float) {
        timerText?.text = Ui.fmtDuration(remainingMs)
        ring?.fraction = fraction
        // Tree grows slowly as the session progresses.
        tree?.growth = (1f - fraction).coerceIn(0f, 1f)
    }

    private fun buildLockUi() {
        val blocking = Prefs.isBlocking(this)
        val limitActive = !blocking && (limitPkg?.let { Prefs.limitReached(this, it) } ?: false)
        val quote = Prefs.motivation(this).ifEmpty { QUOTES[(Calendar.getInstance().get(Calendar.DAY_OF_YEAR)) % QUOTES.size] }

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.deepSeaBackground(this@BlockActivity)
            val pad = Ui.dp(this@BlockActivity, 24)
            setPadding(pad, Ui.dp(this@BlockActivity, 36), pad, pad)
        }

        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        brandRow.addView(ImageView(this).apply {
            val size = Ui.dp(this@BlockActivity, 34)
            layoutParams = LinearLayout.LayoutParams(size, size)
                .apply { rightMargin = Ui.dp(this@BlockActivity, 10) }
            setImageResource(R.drawable.ic_launcher_foreground)
            contentDescription = "BlockOn logo"
        })
        brandRow.addView(Ui.text(this, "BlockOn", 20f, Ui.CREAM, bold = true))
        page.addView(brandRow)
        page.addView(Ui.spacer(this, 18))
        page.addView(Ui.text(
            this,
            when {
                reason == "website" && !blocking -> "WEBSITE BLOCKED"
                reason == "reels" && !blocking -> "REELS / SHORTS BLOCKED"
                limitActive -> "DAILY LIMIT REACHED"
                else -> "FOCUS TIME"
            },
            13f, Ui.MUTED, bold = true
        ).apply { gravity = Gravity.CENTER; letterSpacing = 0.18f })
        page.addView(Ui.spacer(this, 6))
        page.addView(Ui.text(
            this,
            when {
                reason == "website" && !blocking -> "This website is blocked. $quote"
                reason == "reels" && !blocking -> "Short videos are off. $quote"
                limitActive -> "${Apps.label(this, limitPkg ?: "")} opens tomorrow"
                else -> quote
            },
            24f, Ui.CREAM, bold = true
        ).apply { gravity = Gravity.CENTER })
        page.addView(Ui.spacer(this, 28))

        // Ring + countdown
        val ringBox = FrameLayout(this).apply {
            val size = Ui.dp(this@BlockActivity, 300)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        ring = RingView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        ringBox.addView(ring)
        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        timerText = Ui.text(this, "00:00", 58f, Ui.CREAM, bold = true).apply {
            gravity = Gravity.CENTER
        }
        center.addView(timerText)
        center.addView(Ui.text(this, "remaining", 14f, Ui.MUTED).apply { gravity = Gravity.CENTER })
        tree = TreeView(this).apply {
            val size = Ui.dp(this@BlockActivity, 110)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        center.addView(tree)
        ringBox.addView(center)
        page.addView(ringBox)
        page.addView(Ui.spacer(this, 20))

        val endText = when {
            blocking -> "Ends at ${Ui.fmtClockTime(Prefs.activeUntil(this))} · No pause or stop until the timer ends"
            limitActive -> "Blocked until midnight · No pause or stop"
            else -> ""
        }
        page.addView(Ui.text(this, endText, 14f, Ui.MUTED).apply { gravity = Gravity.CENTER })
        page.addView(Ui.spacer(this, 26))

        if ((reason == "reels" || reason == "website") && !blocking) {
            page.addView(Ui.bigButton(this, "Go back") {
                reason = null
                try {
                    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(home)
                } catch (_: Exception) { }
                finish()
            })
        }

        // Bag grid
        val bagCard = Ui.card(this)
        val bagHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bagHeader.addView(Ui.text(this, "Your Bag", 16f, Ui.CREAM, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val allowed = allowedApps()
        bagHeader.addView(Ui.text(this, "${allowed.size} apps", 14f, Ui.ORANGE, bold = true))
        bagCard.addView(bagHeader)
        bagCard.addView(Ui.spacer(this, 14))
        bagCard.addView(bagGrid(allowed))
        page.addView(bagCard)

        val scroll = ScrollView(this).apply {
            background = Ui.deepSeaBackground(this@BlockActivity)
            addView(page)
        }
        setContentView(scroll)
        Ui.entrance(page)

        if (blocking) updateCountdown(Prefs.remainingMs(this), sessionFraction())
        else if (limitActive) updateCountdown(msToMidnight(), midnightFraction())
        else if (reason == "reels" || reason == "website") { timerText?.text = "⏸"; ring?.fraction = 1f; tree?.growth = 0.3f }
    }

    /** Phone + chosen bag, de-duplicated, existing packages only. */
    private fun allowedApps(): List<String> {
        val out = mutableListOf<String>()
        Apps.defaultPhonePackage(this)?.let { out.add(it) }
        for (pkg in Prefs.bag(this).sortedBy { Apps.label(this, it).lowercase() }) {
            if (pkg !in out) out.add(pkg)
        }
        return out.filter { it != limitPkg && (Apps.icon(this, it) != null || it in Prefs.bag(this)) }
    }

    private fun bagGrid(apps: List<String>): LinearLayout {
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var i = 0
        while (i < apps.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in 0 until 4) {
                val idx = i + j
                if (idx < apps.size) {
                    row.addView(bagCell(apps[idx]))
                } else {
                    row.addView(LinearLayout(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                    })
                }
            }
            grid.addView(row)
            if (i + 4 < apps.size) grid.addView(Ui.spacer(this, 14))
            i += 4
        }
        if (apps.isEmpty()) {
            grid.addView(Ui.text(this, "Bag is empty", 14f, Ui.MUTED))
        }
        return grid
    }

    private fun bagCell(pkg: String): LinearLayout {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            isClickable = true
            setOnClickListener { Apps.launch(this@BlockActivity, pkg) }
        }
        val tile = FrameLayout(this).apply {
            background = Ui.rounded(Ui.TILE, 18, this@BlockActivity)
            val size = Ui.dp(this@BlockActivity, 60)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        val isPhone = pkg == Apps.defaultPhonePackage(this)
        if (isPhone) {
            tile.addView(Ui.text(this, "☎", 30f, Ui.ORANGE, bold = true).apply {
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER
                )
            })
        } else {
            tile.addView(ImageView(this).apply {
                val size = Ui.dp(this@BlockActivity, 38)
                layoutParams = FrameLayout.LayoutParams(size, size, Gravity.CENTER)
                Apps.icon(this@BlockActivity, pkg)?.let { setImageDrawable(it) }
            })
        }
        cell.addView(tile)
        cell.addView(Ui.spacer(this, 6))
        cell.addView(Ui.text(this, if (isPhone) "Phone" else Apps.label(this, pkg), 12f, Ui.MUTED).apply {
            gravity = Gravity.CENTER
            maxLines = 1
        })
        return cell
    }

    private fun showWellDone() {
        val minutes = Prefs.pendingWellDoneMin(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = Ui.deepSeaBackground(this@BlockActivity)
            val pad = Ui.dp(this@BlockActivity, 28)
            setPadding(pad, pad, pad, pad)
        }
        page.addView(ImageView(this).apply {
            val size = Ui.dp(this@BlockActivity, 96)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            setImageResource(R.drawable.ic_launcher_foreground)
        })
        page.addView(Ui.spacer(this, 20))
        page.addView(Ui.text(this, "Well done", 34f, Ui.CREAM, bold = true).apply {
            gravity = Gravity.CENTER
        })
        page.addView(Ui.spacer(this, 10))
        page.addView(Ui.text(
            this,
            "You focused ${Ui.fmtMinutes(minutes.toLong())} · ${Prefs.streak(this)} day streak",
            16f, Ui.MUTED
        ).apply { gravity = Gravity.CENTER })
        page.addView(Ui.spacer(this, 14))
        val (badgeIcon, badgeLabel) = Prefs.badge(this)
        page.addView(Ui.text(this, "$badgeIcon  $badgeLabel", 17f, Ui.PEACH, bold = true).apply {
            gravity = Gravity.CENTER
        })
        page.addView(TreeView(this).apply {
            growth = 1f
            val size = Ui.dp(this@BlockActivity, 150)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        })
        page.addView(Ui.spacer(this, 10))
        page.addView(Ui.text(
            this,
            "${Prefs.completions(this)} sessions completed · ${Ui.fmtMinutes(Prefs.statsForDay(this, System.currentTimeMillis()))} focused today",
            14f, Ui.MUTED
        ).apply { gravity = Gravity.CENTER })
        page.addView(Ui.spacer(this, 24))
        page.addView(Ui.bigButton(this, "DONE") {
            Prefs.clearWellDone(this)
            finish()
        })
        setContentView(page)
        page.alpha = 0f
        page.scaleX = 0.96f
        page.scaleY = 0.96f
        page.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(420)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
    }
}
