package app.vetroff.client

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

internal object VpnNotifications {
    const val CHANNEL = "tunnel"

    // Both entry points share this prompt. Denying it must never prevent VPN use.
    fun requestOnce(context: Context, launch: (String) -> Unit): Boolean {
        if (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            == PackageManager.PERMISSION_GRANTED) return false
        val prefs = context.getSharedPreferences("permissions", Context.MODE_PRIVATE)
        if (prefs.getBoolean("askedNotifications", false)) return false
        return try {
            launch(Manifest.permission.POST_NOTIFICATIONS)
            prefs.edit().putBoolean("askedNotifications", true).apply()
            true
        } catch (_: RuntimeException) {
            false
        }
    }

    fun enabled(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun settings(context: Context): Intent {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL) != null
        return Intent(if (channel) Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS else Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .apply { if (channel) putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL) }
    }
}
