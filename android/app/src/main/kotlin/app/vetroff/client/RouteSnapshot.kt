package app.vetroff.client

import android.os.Bundle
import app.vetroff.client.core.AppliedAppRoutes
import app.vetroff.client.core.Profile
import app.vetroff.client.core.ProfileForm
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.TunnelRoutePlan

/** Captured once when the VPN starts. Subscription refreshes may edit the stored profiles later. */
internal class RouteSnapshot(fields: Bundle) {
    val entry = fields.getString("entry").orEmpty()
    val exit = fields.getString("exit")
    val protocols = fields.getString("protocols").orEmpty()
    val mtu = fields.getInt("mtu")
    val ipv6 = fields.getBoolean("ipv6")
    val tcpOnly = fields.getBoolean("tcpOnly")
    val dns = fields.getString("dns").orEmpty()
    val filter = fields.getBoolean("filter")
    val include = fields.getBoolean("include")
    val appCount = fields.getInt("appCount")
    val apps = fields.getIntArray("appUids")?.let { AppliedAppRoutes(include, it) }
    val excluded = fields.getInt("excluded")
    val auto = fields.getBoolean("auto")
    val recover = fields.getBoolean("recover")
    val startup = fields.getLong("startup")
    val lanPort = fields.getInt("lanPort")

    companion object {
        fun capture(request: TunnelRequest, plan: TunnelRoutePlan, dnsFilter: Boolean, appUids: IntArray,
                    startupMs: Long, lanActive: Boolean) = Bundle().apply {
            fun node(profile: Profile) = listOfNotNull(
                profile.name.take(120).ifBlank { null }, profile.protocol.label, ProfileForm.endpointSummary(profile),
            ).joinToString(" · ")
            putString("entry", node(request.profile))
            request.chainExit?.let { putString("exit", node(it)) }
            putString("protocols", listOfNotNull(request.profile.protocol.label, request.chainExit?.protocol?.label)
                .joinToString(" → "))
            putInt("mtu", request.settings.mtu)
            putBoolean("ipv6", plan.ipv6)
            putBoolean("tcpOnly", request.profile.protocol == Protocol.VETROFF && request.settings.vetroffTcpOnly)
            putString("dns", plan.dns.joinToString(", "))
            putBoolean("filter", dnsFilter)
            putBoolean("include", request.include)
            putInt("appCount", appUids.size)
            putIntArray("appUids", appUids)
            putInt("excluded", plan.exclusions.accepted.size)
            putBoolean("auto", request.settings.autoBalance)
            putBoolean("recover", request.autoRecover)
            putLong("startup", startupMs)
            if (lanActive) putInt("lanPort", request.lanConfig.port)
        }
    }
}
