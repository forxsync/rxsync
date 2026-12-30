package org.rxsync.net

import android.content.Context
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import org.rxsync.data.Diag
import org.rxsync.util.Io

/** Поиск устройств по SSDP (UPnP): рассылка M-SEARCH, разбор ответов, чтение имени из описания. */

// ---------- SSDP (UPnP) ----------

internal fun NetDiscovery.Session.startSsdp() {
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
            val until = System.currentTimeMillis() + NetDiscovery.SSDP_MS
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

internal fun NetDiscovery.Session.parseSsdp(pkt: DatagramPacket, seenLocation: MutableSet<String>) {
    val from = pkt.address?.hostAddress ?: return
    if (from.startsWith("127.")) return
    val text = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
    val ssdp = NetDevices.parseSsdp(text)
    // LOCATION приходит от любого устройства в сети: читаем описание только с
    // http-адреса в приватной сети (10/8, 172.16/12, 192.168/16), иначе запрос
    // ушёл бы по чужому URL (например, на localhost или в интернет).
    val safeLoc = if (ssdp.location.isNotEmpty()) UpnpText.safeLocation(ssdp.location) else null
    val host = NetDevices.hostOf(safeLoc, from)
    val fallback = NetDevices.fallbackName(
        ssdp.server,
        org.rxsync.ui.Str.get(org.rxsync.app.R.string.net_upnp_device)
    )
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
internal fun NetDiscovery.Session.fetchFriendlyName(location: String): String {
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
