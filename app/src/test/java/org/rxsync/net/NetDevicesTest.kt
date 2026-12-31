package org.rxsync.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Правила поиска устройств: имена, разбор ответа SSDP, склейка служб одного адреса. */
class NetDevicesTest {

    @Test
    fun cleanNameDropsBracketTailAndCifs() {
        assertEquals("nas", NetDevices.cleanName("nas [c4:3d:c7:5f:07:63]"))
        assertEquals("nas", NetDevices.cleanName("nas (CIFS)"))
        assertEquals("nas", NetDevices.cleanName("  nas  "))
        assertEquals("nas", NetDevices.cleanName("nas (CIFS) [c4:3d:c7:5f:07:63]"))
        assertEquals("", NetDevices.cleanName("   "))
    }

    @Test
    fun cleanNameDropsColonTail() {
        // Строка SERVER из UPnP: «DESKTOP-1: epicforce@outlook.com:» — имя только до «: ».
        assertEquals("DESKTOP-1", NetDevices.cleanName("DESKTOP-1: epicforce@outlook.com:"))
        assertEquals("nas", NetDevices.cleanName("nas:"))
        assertEquals("nas", NetDevices.cleanName("nas: описание [aa:bb]"))
        assertEquals("", NetDevices.cleanName(": мусор"))
    }

    @Test
    fun hostsWithoutKind() {
        val f = NetDevices.Found()
        f.add("nas", "192.168.1.107", 445, "SMB", fromMdns = true)
        f.add("pc", "192.168.1.111", 1900, "UPnP", fromMdns = false)
        assertEquals(listOf("192.168.1.111"), f.hostsWithout("SMB"))
    }

    @Test
    fun parseSsdpReadsServerAndLocation() {
        val text = "HTTP/1.1 200 OK\r\n" +
            "CACHE-CONTROL: max-age=1800\r\n" +
            "SERVER: Linux/5.4 UPnP/1.0 NAS/2.1\r\n" +
            "LOCATION: http://192.168.1.107:5000/desc.xml\r\n" +
            "ST: upnp:rootdevice\r\n\r\n"
        val ssdp = NetDevices.parseSsdp(text)
        assertEquals("Linux/5.4 UPnP/1.0 NAS/2.1", ssdp.server)
        assertEquals("http://192.168.1.107:5000/desc.xml", ssdp.location)
    }

    @Test
    fun parseSsdpKeyCaseAndLfOnly() {
        val text = "server: upnp\nlocation: http://192.168.1.5:80/rootDesc.xml"
        val ssdp = NetDevices.parseSsdp(text)
        assertEquals("upnp", ssdp.server)
        assertEquals("http://192.168.1.5:80/rootDesc.xml", ssdp.location)
    }

    @Test
    fun parseSsdpEmptyWhenNoFields() {
        val ssdp = NetDevices.parseSsdp("HTTP/1.1 200 OK\r\n\r\n")
        assertEquals("", ssdp.server)
        assertEquals("", ssdp.location)
    }

    @Test
    fun fallbackNameUsesServerOrReserve() {
        assertEquals("upnp", NetDevices.fallbackName("upnp", "UPnP-устройство"))
        assertEquals("UPnP-устройство", NetDevices.fallbackName("", "UPnP-устройство"))
        assertEquals(48, NetDevices.fallbackName("x".repeat(100), "UPnP-устройство").length)
    }

    @Test
    fun hostOfLocationOrSender() {
        assertEquals("192.168.1.107", NetDevices.hostOf("http://192.168.1.107:5000/desc.xml", "192.168.1.50"))
        assertEquals("192.168.1.50", NetDevices.hostOf(null, "192.168.1.50"))
        assertEquals("192.168.1.50", NetDevices.hostOf("", "192.168.1.50"))
    }

    @Test
    fun foundMergesServicesByAddress() {
        val f = NetDevices.Found()
        f.add("nas", "192.168.1.107", 445, "SMB", fromMdns = true)
        f.add("nas", "192.168.1.107", 21, "FTP", fromMdns = true)
        val list = f.snapshot()
        assertEquals(1, list.size)
        assertEquals("192.168.1.107", list[0].host)
        // Порт — первый порт службы (445 добавлен первым).
        assertEquals(445, list[0].port)
        assertEquals("SMB, FTP", list[0].kind)
    }

    @Test
    fun foundIgnoresServicePorts() {
        val f = NetDevices.Found()
        f.add("nas", "192.168.1.107", 9, "SMB", fromMdns = true)
        f.add("nas", "192.168.1.107", 1900, "UPnP", fromMdns = false)
        assertEquals(-1, f.snapshot()[0].port)
        f.add("nas", "192.168.1.107", 445, "SMB", fromMdns = true)
        assertEquals(445, f.snapshot()[0].port)
    }

    @Test
    fun foundPrefersMdnsName() {
        val f = NetDevices.Found()
        f.add("Linux UPnP/1.0", "192.168.1.107", 1900, "UPnP", fromMdns = false)
        f.add("nas", "192.168.1.107", 445, "SMB", fromMdns = true)
        assertEquals("nas", f.snapshot()[0].name)
    }

    @Test
    fun foundShorterMdnsName() {
        val f = NetDevices.Found()
        f.add("nas-00-00-00.example.local", "192.168.1.107", 445, "SMB", fromMdns = true)
        f.add("nas-00-00-00", "192.168.1.107", 21, "FTP", fromMdns = true)
        assertEquals("nas-00-00-00", f.snapshot()[0].name)
    }

    @Test
    fun foundNameFallsBackToHost() {
        val f = NetDevices.Found()
        f.add("   ", "192.168.1.107", 21, "FTP", fromMdns = true)
        val d = f.snapshot()[0]
        assertEquals("192.168.1.107", d.name)
        assertEquals("192.168.1.107\n192.168.1.107:21 · FTP", d.caption)
    }

    @Test
    fun foundSeparateAddresses() {
        val f = NetDevices.Found()
        f.add("nas", "192.168.1.107", 445, "SMB", fromMdns = true)
        f.add("router", "192.168.1.1", 1900, "UPnP", fromMdns = false)
        val list = f.snapshot()
        assertEquals(2, list.size)
        assertEquals("nas", list[0].name)
        assertEquals("router", list[1].name)
        assertTrue(list[1].kind == "UPnP")
    }

    @Test
    fun captionWithoutPort() {
        val d = NetDevices.Device("router", "192.168.1.1", -1, "UPnP")
        assertEquals("router\n192.168.1.1 · UPnP", d.caption)
    }
}
