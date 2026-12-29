package com.miskatul.blockon

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.miskatul.blockon.ui.Ocean

/** Home-screen Quick Focus. A tap never starts or stops anything:
 *  it opens a confirm sheet (30m / 45m / 1h / 2h), and only OK
 *  starts the strict focus session. No accidental off. */
class QuickFocusWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val views = RemoteViews(ctx.packageName, R.layout.widget_quick_focus)
            val intent = Intent(ctx, QuickFocusActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val pi = PendingIntent.getActivity(
                ctx, 77, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.widget_root, pi)
            mgr.updateAppWidget(id, views)
        }
    }
}

class QuickFocusActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Ocean.Orange, background = Ocean.Bg)) {
                var mins by remember { mutableStateOf(30) }
                OceanBg {
                    Column(Modifier.fillMaxSize().padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                            .background(Ocean.Card)
                            .border(1.dp, Ocean.Border, RoundedCornerShape(28.dp))
                            .padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            T("Quick Focus", 24, Ocean.Text, true)
                            Spacer(Modifier.height(6.dp))
                            T("How long?", 15, Ocean.Muted)
                            Spacer(Modifier.height(18.dp))
                            Row(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(30 to "30m", 45 to "45m", 60 to "1h", 120 to "2h")
                                    .forEach { (m, label) ->
                                        val sel = mins == m
                                        Box(Modifier.weight(1f).height(52.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(if (sel) Ocean.Orange else Ocean.Bg)
                                            .border(1.dp,
                                                if (sel) Ocean.Orange else Ocean.Border,
                                                RoundedCornerShape(16.dp))
                                            .clickable { mins = m },
                                            contentAlignment = Alignment.Center) {
                                            T(label, 16,
                                                if (sel) Ocean.OnOrange else Ocean.Text, true)
                                        }
                                    }
                            }
                            Spacer(Modifier.height(20.dp))
                            PrimaryBtn("OK · Start focus", Modifier.fillMaxWidth()) {
                                if (Prefs.sessionRunning(this@QuickFocusActivity) ||
                                    Prefs.studyFocusBlocking(this@QuickFocusActivity) ||
                                    Prefs.sleepLocked(this@QuickFocusActivity) ||
                                    Prefs.routineActiveNow(this@QuickFocusActivity) != null) {
                                    Toast.makeText(this@QuickFocusActivity,
                                        "Already running", Toast.LENGTH_SHORT).show()
                                    finish(); return@PrimaryBtn
                                }
                                if (!lockReady(this@QuickFocusActivity)) {
                                    finish(); return@PrimaryBtn
                                }
                                if (Prefs.startSession(this@QuickFocusActivity,
                                        mins, false, "", true, false)) {
                                    Toast.makeText(this@QuickFocusActivity,
                                        "Focus on", Toast.LENGTH_SHORT).show()
                                    startActivity(Intent(this@QuickFocusActivity,
                                        BlockActivity::class.java)
                                        .putExtra("reason", "session")
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                                            Intent.FLAG_ACTIVITY_CLEAR_TOP))
                                } else Toast.makeText(this@QuickFocusActivity,
                                    "Focus already running", Toast.LENGTH_SHORT).show()
                                finish()
                            }
                            Spacer(Modifier.height(10.dp))
                            GhostBtn("Cancel", Modifier.fillMaxWidth()) { finish() }
                        }
                    }
                }
            }
        }
    }
}
