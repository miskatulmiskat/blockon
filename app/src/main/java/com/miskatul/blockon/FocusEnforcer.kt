package com.miskatul.blockon

/*
 * তোমার AccessibilityService-এ যা বদলাবে:
 *
 *   private var enforcer: FocusEnforcer? = null
 *
 *   override fun onServiceConnected() {
 *       super.onServiceConnected()
 *       // sessionActive / shouldBlock: তোমার existing logic বসাও।
 *       // shouldBlock যেন নিজের app, launcher, keyboard, systemui, Bag apps-এ false দেয়।
 *       enforcer = FocusEnforcer(this, ::sessionActive, ::shouldBlock).also { it.start() }
 *   }
 *
 *   override fun onAccessibilityEvent(event: AccessibilityEvent) {
 *       if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
 *           enforcer?.enforce(event.packageName?.toString())
 *       }
 *       // বাকি Shield / website logic আগের মতো
 *   }
 *
 *   override fun onDestroy() {
 *       enforcer?.stop()
 *       super.onDestroy()
 *   }
 *
 * Focus session-এর পুরনো cover / HIDE-REFUSED / lock activity launch code সরিয়ে দাও,
 * নাহলে দুইটা blocker একে অন্যের সাথে লড়বে।
 */

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.telecom.TelecomManager
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class FocusEnforcer(
    private val service: AccessibilityService,
    private val sessionActive: () -> Boolean,
    private val shouldBlock: (String) -> Boolean,
) {
    // অবশ্যই service-এর WindowManager, applicationContext-এর না
    private val wm = service.getSystemService(WindowManager::class.java)
    private val audio = service.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var cover: View? = null

    private val phonePackages = setOfNotNull(
        service.getSystemService(TelecomManager::class.java)?.defaultDialerPackage,
        "com.android.incallui",
        "com.android.server.telecom",
    )

    // কোনো event miss হলেও ধরবে
    private val watchdog = object : Runnable {
        override fun run() {
            enforce(service.rootInActiveWindow?.packageName?.toString())
            handler.postDelayed(this, 700)
        }
    }

    fun start() {
        handler.removeCallbacks(watchdog)
        handler.post(watchdog)
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        hide()
    }

    fun enforce(pkg: String?) {
        val mode = audio.mode
        val inCall = mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL
        val phone = pkg in phonePackages
        val active = sessionActive()

        // call screen কখনো ঢাকা যাবে না
        if (inCall || phone || !active) hide()
        if (pkg == null || phone || !active || !shouldBlock(pkg)) return

        if (!inCall) show()
        val home = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        Log.d(TAG, "BLOCK pkg=$pkg home=$home")
        BlockerEngine.log(service, "FOCUS-ENFORCER BLOCK pkg=$pkg home=$home")
    }

    private fun show() {
        if (cover != null) return
        val view = buildCover()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE,
        )
        try {
            wm.addView(view, params)
        } catch (e: RuntimeException) {
            Log.e(TAG, "COVER-FAILED", e)
            BlockerEngine.log(service, "FOCUS-ENFORCER COVER-FAILED ${e.javaClass.simpleName}")
            return
        }
        cover = view
        // attach হয় পরের frame-এ, তাই পরে check করতে হয়
        handler.postDelayed({
            Log.d(TAG, "COVER-CHECK attached=${view.isAttachedToWindow} shown=${view.isShown}")
            BlockerEngine.log(service, "FOCUS-ENFORCER COVER-CHECK attached=${view.isAttachedToWindow} shown=${view.isShown}")
            if (cover === view && !view.isAttachedToWindow) hide()
        }, 500)
    }

    private fun hide() {
        val view = cover ?: return
        cover = null
        try {
            wm.removeView(view)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "COVER-ALREADY-GONE", e)
        }
    }

    // plain View: overlay-তে ComposeView দিলে আলাদা LifecycleOwner লাগে
    private fun buildCover(): View = LinearLayout(service).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(Color.parseColor("#0B0B0D"))
        addView(TextView(service).apply {
            text = "Focus session is running"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FF7A1A"))
            setPadding(48, 48, 48, 48)
        })
        addView(Button(service).apply {
            text = "Back to BlockOn"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            setOnClickListener {
                service.packageManager.getLaunchIntentForPackage(service.packageName)
                    ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ?.let { service.startActivity(it) }
                hide()
            }
        })
    }

    private companion object {
        const val TAG = "BlockOn"
    }
}
