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
import java.util.regex.Pattern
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

    /** Найденное устройство: имя, адрес, порт службы (если есть) и виды служб (FTP, SMB, UPnP). */
    class Device(val name: String, val host: String, val port: Int, val kind: String) {
        val caption: String
            get() {
                val address = if (port > 0) "$host:$port" else host
                return "$name\n$address · $kind"
            }
    }

    /**
     * Одно устройство может объявлять несколько служб (например, NAS: _smb._tcp на 445 и
     * _workstation._tcp на 9) и отвечать ещё и по SSDP. Всё это склеивается в одну строку по адресу.
     */
    private class Found(val host: String) {
        var name: String = ""
        var nameFromMdns: Boolean = false
        val kinds: LinkedHashSet<String> = LinkedHashSet()
        var port: Int = -1
    }

    interface Listener {
        fun onFound(devices: List<Device>)
        fun onFinished()
    }

    /** Сколько всего идёт поиск. */
    private const val TOTAL_MS = 12000L
    /** Сколько ждём ответы SSDP. */
    private const val SSDP_MS = 4000L
    private val TYPES = listOf("_ftp._tcp.", "_smb._tcp.", "_workstation._tcp.")

    /** Один сеанс поиска; после stop() или TOTAL_MS ресурсы освобождаются. */
    class Session(context: Context, private val listener: Listener) {

        private val app = context.applicationContext
        private val nsd: NsdManager? = try {
            app.getSystemService(Context.NSD_SERVICE) as? NsdManager
        } catch (e: Exception) {
            null
        }
        private val handler = Handler(Looper.getMainLooper())
        private val lock = Any()
        private val found = LinkedHashMap<String, Found>()
        private val queue = ArrayDeque<NsdServiceInfo>()
        private val activeListeners = ArrayList<NsdManager.DiscoveryListener>()
        private var resolving = false
        @Volatile
        private var stopped = false
        @Volatile
        private var ssdpSocket: DatagramSocket? = null
        @Volatile
        private var multicastLock: WifiManager.MulticastLock? = null
        private var ssdpThread: Thread? = null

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

        /** Имя без хвостов вроде «[c4:3d:c7:5f:07:63]» и «(CIFS)». */
        private fun cleanName(raw: String): String {
            var n = raw.trim()
            val br = n.indexOf('[')
            if (br > 0) n = n.substring(0, br).trim()
            n = CIFS_SUFFIX.matcher(n).replaceAll("").trim()
            return n
        }

        private fun add(rawName: String, host: String, port: Int, kind: String, fromMdns: Boolean) {
            synchronized(lock) {
                if (stopped) return
                val f = found.getOrPut(host) { Found(host) }
                val n = cleanName(rawName)
                if (n.isNotEmpty()) {
                    if (f.name.isEmpty()) {
                        f.name = n
                        f.nameFromMdns = fromMdns
                    } else if (fromMdns && !f.nameFromMdns) {
                        // Имя из mDNS (имя устройства) лучше строки SERVER из SSDP.
                        f.name = n
                        f.nameFromMdns = true
                    } else if (f.nameFromMdns && fromMdns && n.length < f.name.length &&
                        f.name.startsWith(n, ignoreCase = true)
                    ) {
                        // «nas-00-00-00» короче и точнее, чем «nas-00-00-00 (CIFS)».
                        f.name = n
                    }
                }
                f.kinds.add(kind)
                // Порт 9 (NetBIOS discard у _workstation._tcp) и 1900 (SSDP) — не порт службы.
                if (port > 0 && port != 9 && port != 1900 && f.port < 0) f.port = port
            }
            val snapshot = snapshotLocked()
            handler.post { if (!stopped) listener.onFound(snapshot) }
        }

        /** Список устройств из накопленных данных; вызывать под lock. */
        private fun snapshotLocked(): List<Device> = synchronized(lock) {
            found.values.map {
                Device(it.name.ifEmpty { it.host }, it.host, it.port, it.kinds.joinToString(", "))
            }
        }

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

        // ---------- SSDP (UPnP) ----------

        private fun startSsdp() {
            val t = Thread {
                var sock: DatagramSocket? = null
                try {
                    try {
                        val wifi = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                        val ml = wifi?.createMulticastLock("rxsync-ssdp")
                        ml?.setReferenceCounted(false)
                        ml?.acquire()
                        multicastLock = ml
                    } catch (ignored: Exception) {
                        // Без блокировки multicast часть устройств не ответит, поиск продолжится.
                    }
                    sock = DatagramSocket()
                    ssdpSocket = sock
                    sock.soTimeout = 800
                    val msg = ("M-SEARCH * HTTP/1.1\r\n" +
                        "HOST: 239.255.255.250:1900\r\n" +
                        "MAN: \"ssdp:discover\"\r\n" +
                        "MX: 2\r\n" +
                        "ST: ssdp:all\r\n\r\n").toByteArray(Charsets.US_ASCII)
                    val target = InetAddress.getByName("239.255.255.250")
                    for (i in 0 until 3) {
                        if (stopped) break
                        sock.send(DatagramPacket(msg, msg.size, target, 1900))
                        Thread.sleep(200)
                    }
                    val until = System.currentTimeMillis() + SSDP_MS
                    val buf = ByteArray(4096)
                    val seenLocation = HashSet<String>()
                    while (!stopped && System.currentTimeMillis() < until) {
                        val pkt = DatagramPacket(buf, buf.size)
                        try {
                            sock.receive(pkt)
                        } catch (e: java.net.SocketTimeoutException) {
                            continue
                        } catch (e: Exception) {
                            break
                        }
                        parseSsdp(pkt, seenLocation)
                    }
                } catch (e: Throwable) {
                    // Поиск прерван, сокет закрыт или сбой разбора ответа — что успели найти, то и вернём.
                    // Фоновый поток не должен ронять приложение: ошибка только записывается в журнал.
                    if (!stopped) Diag.warn("NetDiscovery", e)
                } finally {
                    Io.close(sock)
                }
            }
            t.isDaemon = true
            ssdpThread = t
            t.start()
        }

        private fun parseSsdp(pkt: DatagramPacket, seenLocation: MutableSet<String>) {
            val from = pkt.address?.hostAddress ?: return
            if (from.startsWith("127.")) return
            val text = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
            var server = ""
            var location = ""
            for (line in text.split("\r\n", "\n")) {
                val i = line.indexOf(':')
                if (i <= 0) continue
                val key = line.substring(0, i).trim().uppercase()
                val value = line.substring(i + 1).trim()
                when (key) {
                    "SERVER" -> server = value
                    "LOCATION" -> location = value
                }
            }
            // LOCATION приходит от любого устройства в сети: читаем описание только с
            // http-адреса в приватной сети (10/8, 172.16/12, 192.168/16), иначе запрос
            // ушёл бы по чужому URL (например, на localhost или в интернет).
            val safeLoc = if (location.isNotEmpty()) UpnpText.safeLocation(location) else null
            var host = from
            if (safeLoc != null) {
                try {
                    val h = URI(safeLoc).host
                    if (!h.isNullOrEmpty()) host = h
                } catch (ignored: Exception) {
                    // Ссылка без хоста — такой ответ пропускаем.
                }
            }
            val fallback = server.take(48).ifEmpty { org.rxsync.ui.Str.get(org.rxsync.app.R.string.net_upnp_device) }
            var name = fallback
            // Имя из описания устройства читаем один раз на каждый LOCATION.
            if (safeLoc != null && seenLocation.add(safeLoc) && seenLocation.size <= 8) {
                val friendly = fetchFriendlyName(safeLoc)
                if (friendly.isNotEmpty()) name = friendly
            }
            add(name, host, 1900, "UPnP", fromMdns = false)
        }

        /**
         * Читает <friendlyName> из XML-описания UPnP обычным TCP-сокетом; при неудаче — пустая строка.
         * Системный HttpURLConnection не используется: для http-адреса он всё равно поднимает
         * системный стек TLS, а тот на части прошивок Android 12 падает с AssertionError.
         */
        private fun fetchFriendlyName(location: String): String {
            var socket: Socket? = null
            return try {
                val uri = URI(location)
                if (!"http".equals(uri.scheme, ignoreCase = true)) return ""
                val host = uri.host ?: return ""
                val s = Socket()
                socket = s
                s.connect(InetSocketAddress(host, UpnpText.port(uri)), 1200)
                s.soTimeout = 1200
                s.getOutputStream().write(UpnpText.request(uri).toByteArray(Charsets.US_ASCII))
                s.getOutputStream().flush()
                val buf = ByteArray(8192)
                var total = 0
                val inp = s.getInputStream()
                while (total < buf.size) {
                    val n = inp.read(buf, total, buf.size - total)
                    if (n < 0) break
                    total += n
                }
                UpnpText.friendlyName(UpnpText.body(String(buf, 0, total, Charsets.UTF_8)))
            } catch (e: Throwable) {
                ""
            } finally {
                Io.close(socket)
            }
        }
    }

    private val CIFS_SUFFIX = Pattern.compile("\\s*\\(CIFS\\)\\s*$", Pattern.CASE_INSENSITIVE)

    /** Для отладки и тестов: все имена служб, которые ищем. */
    fun searchTypes(): List<String> = TYPES
}
