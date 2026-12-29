package com.miskatul.blockon

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.Toast

/** Home-screen Quick Focus: one tap starts a strict focus session. */
class QuickFocusWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val views = RemoteViews(ctx.packageName, R.layout.widget_quick_focus)
            val mins = Prefs.getInt(ctx, "sessionMinutes", 25).coerceIn(1, 480)
            views.setTextViewText(R.id.widget_sub, "$mins min focus")
            val intent = Intent(ctx, QuickFocusWidget::class.java).setAction(ACTION_START)
            val pi = PendingIntent.getBroadcast(
                ctx, 77, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.widget_root, pi)
            mgr.updateAppWidget(id, views)
        }
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        if (intent.action != ACTION_START) return
        val mins = Prefs.getInt(ctx, "sessionMinutes", 25).coerceIn(1, 480)
        if (Prefs.startSession(ctx, mins, false, "", true, false)) {
            Toast.makeText(ctx, "Focus on · $mins min", Toast.LENGTH_SHORT).show()
            ctx.startActivity(
                Intent(ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            Toast.makeText(ctx, "Focus already running", Toast.LENGTH_SHORT).show()
        }
    }

    companion object { const val ACTION_START = "com.miskatul.blockon.QUICK_FOCUS" }
}
