package org.rxsync.net

import android.content.Context
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import org.rxsync.data.Diag
import org.rxsync.util.Io

/** Поиск по NetBIOS (запрос имён, UDP 137) и проверка порта 445 у найденных устройств. */

private const val NETBIOS_MS = 2500L
private const val SMB_PORT = 445
private const val SMB_PROBE_MS = 300

internal fun NetDiscovery.Session.startNetbios() {
    val t = Thread {
        var sock: DatagramSocket? = null
        try {
            sock = DatagramSocket()
            sock.broadcast = true
            sock.soTimeout = 400
            netbiosSocket = sock
            val q = NetbiosNames.query()
            for (addr in broadcastAddresses(app)) {
                if (stopped) break
                try {
                    sock.send(DatagramPacket(q, q.size, addr, 137))
                } catch (ignored: Exception) {
                    // Этот адрес недоступен — пробуем следующий.
                }
            }
            val until = System.currentTimeMillis() + NETBIOS_MS
            val buf = ByteArray(1024)
            while (!stopped && System.currentTimeMillis() < until) {
                val pkt = DatagramPacket(buf, buf.size)
                try {
                    sock.receive(pkt)
                } catch (e: java.net.SocketTimeoutException) {
                    continue
                } catch (e: Exception) {
                    break
                }
                val from = pkt.address?.hostAddress ?: continue
                if (from.startsWith("127.")) continue
                val info = NetbiosNames.parse(pkt.data, pkt.length) ?: continue
                if (info.name.isEmpty()) continue
                add(info.name, from, SMB_PORT, "SMB", fromMdns = false)
            }
        } catch (e: Throwable) {
            if (!stopped) Diag.warn("NetDiscovery", e)
        } finally {
            Io.close(sock)
        }
    }
    t.isDaemon = true
    t.start()
}

/** Широковещательные адреса: общий 255.255.255.255 и адрес подсети Wi‑Fi, если известен. */
private fun broadcastAddresses(app: Context): List<InetAddress> {
    val out = ArrayList<InetAddress>()
    try {
        out.add(InetAddress.getByName("255.255.255.255"))
    } catch (ignored: Exception) {
    }
    try {
        val wifi = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val info = wifi?.dhcpInfo ?: return out
        val ip = info.ipAddress
        val mask = info.netmask
        if (ip != 0 && mask != 0) {
            val b = (ip and mask) or mask.inv()
            out.add(
                InetAddress.getByAddress(
                    byteArrayOf(
                        (b and 0xFF).toByte(),
                        ((b shr 8) and 0xFF).toByte(),
                        ((b shr 16) and 0xFF).toByte(),
                        ((b shr 24) and 0xFF).toByte()
                    )
                )
            )
        }
    } catch (ignored: Exception) {
    }
    return out
}

/** Проверка порта 445 у найденных устройств: открытый порт — признак SMB. Повторяется, пока идёт
 * поиск, чтобы подхватить и устройства, найденные позже. */
internal fun NetDiscovery.Session.startSmbProbe() {
    val t = Thread {
        try {
            while (!stopped) {
                val hosts = hostsWithout("SMB")
                for (h in hosts) {
                    if (stopped) break
                    if (portOpen(h, SMB_PORT)) add("", h, SMB_PORT, "SMB", fromMdns = false)
                }
                Thread.sleep(if (hosts.isEmpty()) 300 else 100)
            }
        } catch (e: Throwable) {
            if (!stopped) Diag.warn("NetDiscovery", e)
        }
    }
    t.isDaemon = true
    t.start()
}

private fun portOpen(host: String, port: Int): Boolean {
    var s: Socket? = null
    return try {
        val sock = Socket()
        s = sock
        sock.connect(InetSocketAddress(host, port), SMB_PROBE_MS)
        true
    } catch (e: Exception) {
        false
    } finally {
        Io.close(s)
    }
}
