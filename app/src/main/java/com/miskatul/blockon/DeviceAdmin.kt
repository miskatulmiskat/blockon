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
    }
    override fun onDisabled(context: Context, intent: Intent) {
        Toast.makeText(context, "BlockOn uninstall protection off", Toast.LENGTH_SHORT).show()
    }
}
