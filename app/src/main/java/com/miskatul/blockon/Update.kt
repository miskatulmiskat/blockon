package com.miskatul.blockon

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.miskatul.blockon.ui.Ocean
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * In-app update check + one-click download.
 *
 * Network use is limited to one unauthenticated GET of the public
 * GitHub "latest release" JSON (at most every 12 hours, on launch)
 * and downloading the release APK when the user taps Update.
 * Nothing about the user or the phone is sent.
 */
object UpdateChecker {
    data class Info(val version: String, val url: String)

    private const val API =
        "https://api.github.com/repos/miskatulmiskat/blockon/releases/latest"
    private const val CHANNEL = "updates"
    private const val NOTIF_ID = 4711
    private const val THROTTLE_MS = 12L * 60 * 60 * 1000
    const val ACTION_DOWNLOAD = "com.miskatul.blockon.UPDATE_DOWNLOAD"

    /** Newer release known to the UI, or null. */
    var available by mutableStateOf<Info?>(null)
        private set
    /** 0f..1f while downloading, -1f when idle. */
    var progress by mutableStateOf(-1f)
        private set
    var failed by mutableStateOf(false)
        private set

    private fun versionParts(v: String): List<Int> =
        v.trim().removePrefix("v").split(".")
            .map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }

    private fun isNewer(remote: String, local: String): Boolean {
        val r = versionParts(remote); val l = versionParts(local)
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }; val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    /** Call on app launch. Background thread, silent on any failure. */
    fun checkOnLaunch(ctx: Context) {
        val app = ctx.applicationContext
        // Restore a previously found update so the card shows instantly.
        val savedV = Prefs.getStr(app, "updateVersion")
        val savedU = Prefs.getStr(app, "updateUrl")
        if (savedV.isNotEmpty() && savedU.isNotEmpty() &&
            isNewer(savedV, BuildConfig.VERSION_NAME) &&
            Prefs.getStr(app, "updateSnoozed") != savedV
        ) available = Info(savedV, savedU)

        val last = Prefs.getLong(app, "updateLastCheck")
        if (System.currentTimeMillis() - last < THROTTLE_MS) return
        thread(name = "update-check") {
            try {
                val conn = (URL(API).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000; readTimeout = 8000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "BlockOn-Android")
                }
                if (conn.responseCode != 200) { conn.disconnect(); return@thread }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                Prefs.setLong(app, "updateLastCheck", System.currentTimeMillis())
                val json = JSONObject(body)
                val tag = json.optString("tag_name").removePrefix("v")
                var apkUrl = ""
                val assets = json.optJSONArray("assets")
                if (assets != null) for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    if (a.optString("name") == "blockon.apk")
                        apkUrl = a.optString("browser_download_url")
                }
                if (tag.isEmpty() || apkUrl.isEmpty()) return@thread
                if (!isNewer(tag, BuildConfig.VERSION_NAME)) {
                    Prefs.setStr(app, "updateVersion", "")
                    Prefs.setStr(app, "updateUrl", "")
                    available = null
                    return@thread
                }
                Prefs.setStr(app, "updateVersion", tag)
                Prefs.setStr(app, "updateUrl", apkUrl)
                if (Prefs.getStr(app, "updateSnoozed") != tag) {
                    available = Info(tag, apkUrl)
                    if (Prefs.getStr(app, "updateNotified") != tag) {
                        Prefs.setStr(app, "updateNotified", tag)
                        notifyAvailable(app, Info(tag, apkUrl))
                    }
                }
            } catch (_: Exception) {
                // Offline or GitHub unreachable: stay silent, retry next launch
                // after the throttle window (last-check only set on success).
            }
        }
    }

    fun snooze(ctx: Context) {
        available?.let { Prefs.setStr(ctx, "updateSnoozed", it.version) }
        available = null
        NotificationManagerCompat.from(ctx).cancel(NOTIF_ID)
    }

    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "New BlockOn versions" })
    }

    private fun canNotify(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED

    private fun downloadPendingIntent(ctx: Context, info: Info): PendingIntent {
        val intent = Intent(ctx, UpdateReceiver::class.java).apply {
            action = ACTION_DOWNLOAD
            putExtra("version", info.version)
            putExtra("url", info.url)
        }
        return PendingIntent.getBroadcast(
            ctx, NOTIF_ID, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun notifyAvailable(ctx: Context, info: Info) {
        ensureChannel(ctx)
        if (!canNotify(ctx)) return
        val pi = downloadPendingIntent(ctx, info)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_blockon)
            .setContentTitle("BlockOn v${info.version} available")
            .setContentText("Tap Update to download and install.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .addAction(0, "Update", pi)
            .build()
        try { NotificationManagerCompat.from(ctx).notify(NOTIF_ID, n) }
        catch (_: SecurityException) { }
    }

    private fun notifyProgress(ctx: Context, version: String, pct: Int) {
        ensureChannel(ctx)
        if (!canNotify(ctx)) return
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_blockon)
            .setContentTitle("Downloading BlockOn v$version")
            .setContentText("$pct%")
            .setProgress(100, pct, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        try { NotificationManagerCompat.from(ctx).notify(NOTIF_ID, n) }
        catch (_: SecurityException) { }
    }

    private fun notifyFailed(ctx: Context, info: Info) {
        ensureChannel(ctx)
        if (!canNotify(ctx)) return
        val pi = downloadPendingIntent(ctx, info)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_blockon)
            .setContentTitle("Update download failed")
            .setContentText("Tap to retry.")
            .setAutoCancel(true)
            .setContentIntent(pi)
            .addAction(0, "Retry", pi)
            .build()
        try { NotificationManagerCompat.from(ctx).notify(NOTIF_ID, n) }
        catch (_: SecurityException) { }
    }

    /**
     * Download the APK to cache and open the system installer.
     * Safe to call from UI or the notification receiver.
     */
    fun startDownload(ctx: Context, info: Info) {
        if (progress >= 0f) return
        val app = ctx.applicationContext
        // Android 8+: installing needs the per-app "install unknown
        // apps" grant. Send the user to that setting first; they tap
        // Update again afterwards.
        if (!app.packageManager.canRequestPackageInstalls()) {
            try {
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + app.packageName))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Toast.makeText(app, "Allow installs, then tap Update again",
                    Toast.LENGTH_LONG).show()
            } catch (_: Exception) { }
            return
        }
        failed = false
        progress = 0f
        notifyProgress(app, info.version, 0)
        thread(name = "update-download") {
            try {
                val dir = File(app.cacheDir, "updates").apply { mkdirs() }
                val out = File(dir, "blockon-${info.version}.apk")
                val conn = (URL(info.url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000; readTimeout = 30000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "BlockOn-Android")
                }
                if (conn.responseCode !in 200..299) {
                    conn.disconnect(); throw IllegalStateException("HTTP " + conn.responseCode)
                }
                val total = conn.contentLengthLong
                var done = 0L
                var lastPct = -1
                conn.inputStream.use { input ->
                    out.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            output.write(buf, 0, read)
                            done += read
                            if (total > 0) {
                                val pct = (done * 100 / total).toInt().coerceIn(0, 100)
                                progress = pct / 100f
                                if (pct != lastPct) {
                                    lastPct = pct
                                    notifyProgress(app, info.version, pct)
                                }
                            }
                        }
                    }
                }
                conn.disconnect()
                if (out.length() <= 0L) throw IllegalStateException("Empty download")
                progress = -1f
                NotificationManagerCompat.from(app).cancel(NOTIF_ID)
                install(app, out)
            } catch (_: Exception) {
                progress = -1f
                failed = true
                if (available == null) available = info
                notifyFailed(app, info)
            }
        }
    }

    private fun install(ctx: Context, apk: File) {
        try {
            val uri = FileProvider.getUriForFile(ctx, "com.miskatul.blockon.files", apk)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
        } catch (_: Exception) {
            failed = true
        }
    }
}

/** Notification "Update" / "Retry" action target. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != UpdateChecker.ACTION_DOWNLOAD) return
        val version = intent.getStringExtra("version") ?: return
        val url = intent.getStringExtra("url") ?: return
        UpdateChecker.startDownload(context, UpdateChecker.Info(version, url))
    }
}

/**
 * Premium animated update card, shown above the tabs when a newer
 * release is known. Shimmer sweep + pulsing icon + spring entrance;
 * animated progress while downloading.
 */
@Composable
fun UpdateCard() {
    val ctx = LocalContext.current
    val info = UpdateChecker.available
    AnimatedVisibility(
        visible = info != null,
        enter = slideInVertically(spring(dampingRatio = 0.75f, stiffness = 260f)) { -it } +
            expandVertically() + fadeIn(tween(300)),
        exit = shrinkVertically() + fadeOut(tween(200))
    ) {
        if (info != null) {
            val downloading = UpdateChecker.progress >= 0f
            val animatedProgress by animateFloatAsState(
                if (downloading) UpdateChecker.progress else 0f,
                tween(350), label = "updateProgress")
            val infinite = rememberInfiniteTransition(label = "updateShimmer")
            val shimmer by infinite.animateFloat(
                0f, 1f,
                infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
                label = "shimmer")
            val pulse by infinite.animateFloat(
                1f, 1.12f,
                infiniteRepeatable(tween(900), RepeatMode.Reverse),
                label = "pulse")
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(Ocean.RadiusCard))
                    .background(Brush.linearGradient(
                        listOf(Ocean.DeepOrange, Ocean.Orange, Ocean.DeepOrange),
                        start = Offset(shimmer * 900f - 450f, 0f),
                        end = Offset(shimmer * 900f, 300f)))
                    .border(1.dp, Ocean.Orange.copy(alpha = .6f),
                        RoundedCornerShape(Ocean.RadiusCard))
                    .padding(16.dp)
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(42.dp)
                                .graphicsLayer(scaleX = pulse, scaleY = pulse)
                                .clip(CircleShape)
                                .background(Ocean.OnOrange.copy(alpha = .16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.SystemUpdate, null,
                                tint = Ocean.OnOrange, modifier = Modifier.size(23.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            T("BlockOn v${info.version} available", 16, Ocean.OnOrange, true)
                            T(when {
                                downloading ->
                                    "Downloading ${(animatedProgress * 100).toInt()}%"
                                UpdateChecker.failed -> "Download failed. Try again."
                                else -> "One tap to update."
                            }, 13, Ocean.OnOrange.copy(alpha = .85f))
                        }
                    }
                    if (downloading) {
                        Spacer(Modifier.height(12.dp))
                        Box(Modifier.fillMaxWidth().height(8.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(Ocean.OnOrange.copy(alpha = .22f))) {
                            Box(Modifier.fillMaxWidth(animatedProgress.coerceIn(0f, 1f))
                                .height(8.dp).clip(RoundedCornerShape(99.dp))
                                .background(Ocean.OnOrange))
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier.weight(1f).height(48.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .background(Ocean.OnOrange)
                                .clickable(enabled = !downloading) {
                                    UpdateChecker.startDownload(ctx, info)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            T(if (downloading) "Downloading…"
                              else if (UpdateChecker.failed) "Retry" else "Update",
                                15, Ocean.Orange, true)
                        }
                        Box(
                            Modifier.height(48.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .border(1.dp, Ocean.OnOrange.copy(alpha = .55f),
                                    RoundedCornerShape(99.dp))
                                .clickable(enabled = !downloading) {
                                    UpdateChecker.snooze(ctx)
                                }
                                .padding(horizontal = 20.dp),
                            contentAlignment = Alignment.Center
                        ) { T("Later", 15, Ocean.OnOrange, true) }
                    }
                }
            }
        }
    }
}
