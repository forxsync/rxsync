package org.rxsync.net

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.ArrayDeque
import org.rxsync.data.Diag
import org.rxsync.util.Io

/**
 * Поиск устройств в локальной сети.
 *
 * Два источника:
 *  - mDNS (DNS-SD) через системный NsdManager: службы _ftp._tcp, _smb._tcp, _workstation._tcp;
 *  - SSDP (UPnP): широковещательный M-SEARCH на 239.255.255.250:1900, у ответивших
 *    устройств по возможности читается имя (friendlyName) из описания.
 *
 * Все ответы приходят в главный поток (Handler(Looper.getMainLooper())).
 */
object NetDiscovery {

    interface Listener {
        fun onFound(devices: List<NetDevices.Device>)
        fun onFinished()
    }

    /** Сколько всего идёт поиск. */
    private const val TOTAL_MS = 12000L
    /** Сколько ждём ответы SSDP. */
    internal const val SSDP_MS = 4000L
    private val TYPES = listOf("_ftp._tcp.", "_smb._tcp.", "_workstation._tcp.")

    /** Один сеанс поиска; после stop() или TOTAL_MS ресурсы освобождаются. */
    class Session(context: Context, private val listener: Listener) {

        internal val app = context.applicationContext
        private val nsd: NsdManager? = try {
            app.getSystemService(Context.NSD_SERVICE) as? NsdManager
        } catch (e: Exception) {
            null
        }
        private val handler = Handler(Looper.getMainLooper())
        private val lock = Any()
        private val found = NetDevices.Found()
        private val queue = ArrayDeque<NsdServiceInfo>()
        private val activeListeners = ArrayList<NsdManager.DiscoveryListener>()
        private var resolving = false
        @Volatile
        internal var stopped = false
        @Volatile
        internal var ssdpSocket: DatagramSocket? = null
        @Volatile
        internal var multicastLock: WifiManager.MulticastLock? = null
        internal var ssdpThread: Thread? = null

        private val finishTask = Runnable { finish() }

        fun start() {
            handler.postDelayed(finishTask, TOTAL_MS)
            startSsdp()
            val manager = nsd
            if (manager != null) {
                for (type in TYPES) startType(manager, type)
            }
        }

        /** Прервать поиск (диалог закрыт). */
        fun stop() {
            synchronized(lock) {
                if (stopped) return
                stopped = true
                queue.clear()
            }
            handler.removeCallbacks(finishTask)
            stopListeners()
        }

        private fun finish() {
            synchronized(lock) {
                if (stopped) return
                stopped = true
                queue.clear()
            }
            handler.removeCallbacks(finishTask)
            stopListeners()
            listener.onFound(snapshotLocked())
            listener.onFinished()
        }

        /** Останавливает прослушивание mDNS и закрывает SSDP-сокет. */
        private fun stopListeners() {
            val manager = nsd
            for (l in ArrayList(activeListeners)) Io.close { manager?.stopServiceDiscovery(l) }
            activeListeners.clear()
            closeSsdp()
        }

        private fun closeSsdp() {
            Io.close(ssdpSocket)
            Io.close { multicastLock?.release() }
            multicastLock = null
        }

        internal fun add(rawName: String, host: String, port: Int, kind: String, fromMdns: Boolean) {
            synchronized(lock) {
                if (stopped) return
                found.add(rawName, host, port, kind, fromMdns)
            }
            val snapshot = snapshotLocked()
            handler.post { if (!stopped) listener.onFound(snapshot) }
        }

        /** Список устройств из накопленных данных; вызывать под lock. */
        private fun snapshotLocked(): List<NetDevices.Device> = synchronized(lock) { found.snapshot() }

        // ---------- mDNS (NsdManager) ----------

        private fun startType(manager: NsdManager, type: String) {
            val l = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}

                override fun onServiceFound(service: NsdServiceInfo) {
                    synchronized(lock) {
                        if (stopped) return
                        queue.add(service)
                        // NsdManager разрешает только одно resolve за раз — очередь.
                        if (!resolving) resolveNextLocked(manager)
                    }
                }

                override fun onServiceLost(service: NsdServiceInfo) {}

                override fun onDiscoveryStopped(serviceType: String) {}

                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    Io.close { manager.stopServiceDiscovery(this) }
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                    Io.close { manager.stopServiceDiscovery(this) }
                }
            }
            activeListeners.add(l)
            try {
                manager.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l)
            } catch (ignored: Exception) {
                // Ошибка придёт в onStartDiscoveryFailed — поиск просто не начнётся.
            }
        }

        private fun resolveNextLocked(manager: NsdManager) {
            val info = queue.poll()
            if (info == null) {
                resolving = false
                return
            }
            resolving = true
            try {
                manager.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        synchronized(lock) {
                            resolving = false
                            if (!stopped) resolveNextLocked(manager)
                        }
                    }

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        addNsd(serviceInfo)
                        synchronized(lock) {
                            resolving = false
                            if (!stopped) resolveNextLocked(manager)
                        }
                    }
                })
            } catch (e: Exception) {
                resolving = false
                if (!stopped) resolveNextLocked(manager)
            }
        }

        private fun addNsd(info: NsdServiceInfo) {
            val host = try {
                info.host?.hostAddress
            } catch (e: Exception) {
                null
            } ?: return
            // Только IPv4: в поле адреса сервера нужен обычный адрес.
            if (host.isEmpty() || host.contains(":")) return
            val type = info.serviceType ?: ""
            val kind = when {
                type.startsWith("_ftp") -> "FTP"
                type.startsWith("_smb") || type.startsWith("_workstation") -> "SMB"
                else -> "mDNS"
            }
            val name = (info.serviceName ?: "").trim().ifEmpty { host }
            add(name, host, info.port, kind, fromMdns = true)
        }

    }

    /** Для отладки и тестов: все имена служб, которые ищем. */
    fun searchTypes(): List<String> = TYPES
}
