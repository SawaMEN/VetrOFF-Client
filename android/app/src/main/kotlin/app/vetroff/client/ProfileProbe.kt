package app.vetroff.client

import android.content.Context
import app.vetroff.client.core.ChainConfig
import app.vetroff.client.core.Profile
import app.vetroff.client.core.Protocol
import com.vetroff.androidsdk.Androidsdk
import java.io.IOException

/** An inactive route uses exactly the same adapter(s) as the VPN, without attaching a TUN. */
internal object ProfileProbe {
    fun measure(context: Context, profile: Profile, exit: Profile?, onStarted: (Process) -> Unit = {}): Long {
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        if (exit != null && !ChainConfig.canChain(profile, exit)) throw IOException("Incompatible chain")
        if (profile.protocol == Protocol.VETROFF) {
            return Androidsdk.probeLatency(profile.link.substringBefore('#'))
                .takeIf { it in 1..7000 } ?: throw IOException("Invalid probe duration")
        }
        return SocksTunnel.prepare(context, profile, exit, onStarted, captureLogs = false) {
            Thread.currentThread().isInterrupted
        }.use { it.measureInternet() }
    }
}
