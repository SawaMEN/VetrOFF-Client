package app.vetroff.client

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import app.vetroff.client.core.ConnectionStatus

/** Internal entry point: only the system tile can request these actions through the app. */
class QuickVpnActivity : Activity() {
    private var initiated = false
    private var profileId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initiated = savedInstanceState?.getBoolean("initiated") ?: false
        profileId = savedInstanceState?.getString("profile")
        setContentView(TextView(this).apply {
            text = "VetrOFF VPN"
            setPadding(32, 24, 32, 24)
        })
    }

    override fun onPostResume() {
        super.onPostResume()
        if (initiated) return
        initiated = true
        if (getSystemService(KeyguardManager::class.java).isDeviceLocked) {
            finish()
            return
        }
        TunnelClient.refresh(this)
        when (intent.action) {
            DISCONNECT -> {
                if (TunnelClient.alwaysOn) {
                    try {
                        startActivity(Intent(android.provider.Settings.ACTION_VPN_SETTINGS))
                    } catch (_: android.content.ActivityNotFoundException) {
                        Toast.makeText(this, "Отключите постоянный VPN в настройках Android.", Toast.LENGTH_SHORT).show()
                    }
                    finish()
                    return
                }
                if (TunnelClient.status == ConnectionStatus.READY || TunnelClient.status == ConnectionStatus.STARTING) {
                    perform { startService(Intent(this, TunnelService::class.java).setAction(TunnelService.STOP)) }
                } else finish()
            }
            CONNECT -> {
                if (TunnelClient.status.isActive) {
                    finish()
                    return
                }
                val selected = TunnelSettingsStore(this).startProfile(ProfileStore(this).read())
                if (selected == null) {
                    Toast.makeText(this, "Добавьте или выберите совместимый профиль", Toast.LENGTH_SHORT).show()
                    startActivity(Intent(this, MainActivity::class.java))
                    finish()
                    return
                }
                profileId = selected.id
                val permission = VpnService.prepare(this)
                if (permission == null) prepareNotification()
                else startActivityForResult(permission, VPN_PERMISSION)
            }
            else -> finish()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("initiated", initiated)
        outState.putString("profile", profileId)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Android VPN consent uses activity results")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == VPN_PERMISSION) {
            if (resultCode == RESULT_OK) prepareNotification() else finish()
        }
    }

    private fun prepareNotification() {
        if (!VpnNotifications.requestOnce(this) { requestPermissions(arrayOf(it), NOTIFICATION_PERMISSION) }) connect()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (requestCode == NOTIFICATION_PERMISSION) connect()
    }

    private fun connect() {
        TunnelClient.refresh(this)
        if (getSystemService(KeyguardManager::class.java).isDeviceLocked || TunnelClient.status.isActive) {
            finish()
            return
        }
        val profile = TunnelSettingsStore(this).startProfile(ProfileStore(this).read())
        if (profile == null || profile.id != profileId || profile.removedFromSubscription) {
            Toast.makeText(this, "Выбранный профиль изменился", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        perform { startForegroundService(TunnelClient.startIntent(this, profile)) }
    }

    private fun perform(action: () -> Unit) {
        try {
            action()
        } catch (_: IllegalStateException) {
            Toast.makeText(this, "Android отклонил действие VPN", Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(this, "Android не разрешил действие VPN", Toast.LENGTH_SHORT).show()
        } finally {
            finish()
        }
    }

    companion object {
        const val CONNECT = "app.vetroff.client.tile.CONNECT"
        const val DISCONNECT = "app.vetroff.client.tile.DISCONNECT"
        private const val VPN_PERMISSION = 100
        private const val NOTIFICATION_PERMISSION = 101
    }
}
