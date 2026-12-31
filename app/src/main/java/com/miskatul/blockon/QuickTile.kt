package com.miskatul.blockon

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Quick Settings tile (v4.33 feature 2). Same rule as the home-screen
 * widget: a tap never starts or stops anything by itself. With no
 * lock running it opens the QuickFocusActivity confirm sheet
 * (30m / 45m / 1h / 2h, OK starts); while a session / study / Sleep /
 * routine lock runs the tile shows active and a tap just opens
 * BlockOn — there is no accidental off from the shade.
 *
 * Manifest (inside <application>):
 * <service android:name=".QuickFocusTileService" android:exported="true"
 *     android:label="Quick Focus"
 *     android:icon="@drawable/ic_stat_blockon"
 *     android:permission="android.permission.BIND_QUICK_SETTINGS_TILE">
 *   <intent-filter>
 *     <action android:name="android.service.quicksettings.action.QS_TILE"/>
 *   </intent-filter>
 *   <meta-data android:name="android.service.quicksettings.ACTIVE_TILE"
 *       android:value="true"/>
 * </service>
 *
 * Coordinator: call QuickFocusTileService.requestUpdate(ctx) after a
 * session starts/ends (Prefs.startSession / finishSession are the
 * natural spots) so the tile state never goes stale. Features433
 * already calls it on boot/app open and after a flip-to-focus start.
 */
class QuickFocusTileService : TileService() {

    override fun onTileAdded() {
        super.onTileAdded()
        updateTile()
    }

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        val running = lockRunningNow()
        val intent = if (running)
            Intent(this, MainActivity::class.java)
        else
            Intent(this, QuickFocusActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            val pi = PendingIntent.getActivity(
                this, 43340, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
        updateTile()
    }

    private fun lockRunningNow(): Boolean =
        Prefs.sessionBlockingNow(this) || Prefs.studyFocusBlocking(this) ||
            Prefs.sleepLocked(this) || Prefs.routineActiveNow(this) != null

    private fun updateTile() {
        val tile = qsTile ?: return
        val running = lockRunningNow()
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Quick Focus"
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = when {
                Prefs.sessionEnd(this) > System.currentTimeMillis() &&
                    Prefs.sessionBlockingNow(this) ->
                    "Focus · ends ${clock(Prefs.sessionEnd(this))}"
                Prefs.studyFocusBlocking(this) -> "Study on"
                Prefs.sleepLocked(this) -> "Sleep routine on"
                Prefs.routineActiveNow(this) != null ->
                    "Routine · ${Prefs.routineActiveNow(this)?.name ?: ""}"
                else -> "Tap to start"
            }
        }
        try {
            tile.icon = Icon.createWithResource(this, R.drawable.ic_stat_blockon)
        } catch (_: Exception) {}
        tile.updateTile()
    }

    companion object {
        /** Ask the system to rebind the tile so its state refreshes. */
        fun requestUpdate(c: Context) {
            try {
                TileService.requestListeningState(
                    c, ComponentName(c, QuickFocusTileService::class.java))
            } catch (_: Exception) {}
        }
    }
}
