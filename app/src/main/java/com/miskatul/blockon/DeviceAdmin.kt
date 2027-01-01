package com.miskatul.blockon

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

/** Anti-uninstall: while Device Admin is on, Android refuses to
 *  uninstall BlockOn. Turning it off needs Settings, which the
 *  accessibility lock guard covers during focus/sleep/routine. */
class BlockOnDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        Toast.makeText(context, "BlockOn uninstall protection on", Toast.LENGTH_SHORT).show()
        // Back from the Settings device-admin screen did not return
        // on some OEMs: bring BlockOn forward ourselves.
        try {
            context.startActivity(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (_: Exception) {}
    }
    override fun onDisabled(context: Context, intent: Intent) {
        Toast.makeText(context, "BlockOn uninstall protection off", Toast.LENGTH_SHORT).show()
    }
}
