package dev.odinportal.lumen.core.pchost

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Sunshine and Apollo announce themselves as `_nvstream._tcp` over mDNS (as GameStream did); Moonlight finds them the same
 * way. Runs only while the PC streaming screen is open. Only hosts on the local network are offered.
 */
class NsdHostDiscovery(context: Context) : HostDiscovery {
    private val nsd = context.applicationContext.getSystemService(NsdManager::class.java)
    private val mutable = MutableStateFlow<List<FoundHost>>(emptyList())
    override val hosts: StateFlow<List<FoundHost>> = mutable.asStateFlow()

    private var listener: NsdManager.DiscoveryListener? = null
    private val pending = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    @Synchronized
    override fun start() {
        if (listener != null || nsd == null) return
        mutable.value = emptyList()
        val discovery = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = clear()
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceFound(info: NsdServiceInfo) = enqueue(info)
            override fun onServiceLost(info: NsdServiceInfo) {
                mutable.update { list -> list.filterNot { it.name == info.serviceName } }
            }
        }
        listener = discovery
        try {
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discovery)
        } catch (_: RuntimeException) {
            listener = null
        }
    }

    @Synchronized
    override fun stop() {
        val active = listener ?: return
        listener = null
        pending.clear()
        try {
            nsd?.stopServiceDiscovery(active)
        } catch (_: RuntimeException) {
        }
    }

    @Synchronized
    private fun clear() {
        listener = null
    }

    @Synchronized
    private fun enqueue(info: NsdServiceInfo) {
        pending.addLast(info)
        resolveNext()
    }

    /** NsdManager resolves one service at a time before Android 14. */
    @Synchronized
    @Suppress("DEPRECATION")
    private fun resolveNext() {
        if (resolving || listener == null) return
        val next = pending.removeFirstOrNull() ?: return
        resolving = true
        try {
            nsd?.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = done(null)
                override fun onServiceResolved(info: NsdServiceInfo) = done(info)
            })
        } catch (_: RuntimeException) {
            resolving = false
        }
    }

    @Suppress("DEPRECATION")
    private fun done(info: NsdServiceInfo?) {
        // IPv4 only: a link-local IPv6 address needs its interface, which can't be kept in an address
        val host = (info?.host as? java.net.Inet4Address)?.hostAddress
        if (info != null && host != null && HostAddress.isLocal(host)) {
            val found = FoundHost(info.serviceName.ifBlank { host }, HostAddress(host, info.port.takeIf { it > 0 } ?: PcHostApi.DEFAULT_HTTP_PORT))
            mutable.update { list -> (list.filterNot { it.name == found.name || it.address == found.address } + found).sortedBy { it.name.lowercase() } }
        }
        synchronized(this) { resolving = false }
        resolveNext()
    }

    companion object {
        const val SERVICE_TYPE = "_nvstream._tcp"
    }
}
