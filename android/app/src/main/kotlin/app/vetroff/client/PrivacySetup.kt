package app.vetroff.client

import android.content.SharedPreferences
import org.json.JSONObject

/** Only these global defaults belong to quick setup. Profile overrides and routing stay intact. */
internal data class PrivacySetup(
    val mtu: Int,
    val dns4: String,
    val dns6: String,
    val recover: Boolean,
    val sharing: Boolean,
) {
    private fun encode() = JSONObject().put("mtu", mtu).put("dns4", dns4).put("dns6", dns6)
        .put("recover", recover).put("sharing", sharing).toString()

    private fun write(editor: SharedPreferences.Editor) {
        editor.putInt("mtu", mtu).putString("dns4", dns4).putString("dns6", dns6)
            .putBoolean("autoRecover", recover).putBoolean("lanEnabled", sharing).apply()
    }

    companion object {
        const val BACKUP = "privacySetupBackup"
        val recommended = PrivacySetup(1400, "1.1.1.1", "2606:4700:4700::1111", true, false)

        fun current(settings: TunnelSettings, sharing: Boolean) =
            PrivacySetup(settings.mtu, settings.dns4, settings.dns6, settings.autoRecover, sharing)

        fun original(prefs: SharedPreferences): PrivacySetup? = runCatching {
            val obj = JSONObject(prefs.getString(BACKUP, null) ?: return null)
            PrivacySetup(obj.getInt("mtu"), obj.getString("dns4"), obj.getString("dns6"),
                obj.getBoolean("recover"), obj.getBoolean("sharing")).also {
                require(it.mtu in TunnelSettings.MTU_RANGE)
                require(TunnelSettings.validDns(it.dns4, false) && TunnelSettings.validDns(it.dns6, true))
            }
        }.getOrNull()

        fun configure(prefs: SharedPreferences, before: PrivacySetup) {
            val editor = prefs.edit()
            // One atomic preferences update. Re-applying must not overwrite the original values.
            if (original(prefs) == null) editor.putString(BACKUP, before.encode())
            recommended.write(editor)
        }

        fun restore(prefs: SharedPreferences): Boolean {
            val saved = original(prefs) ?: return false
            saved.write(prefs.edit().remove(BACKUP))
            return true
        }
    }
}
