package org.rxsync.net

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Чтение описания UPnP: проверка адреса, запрос, тело ответа, имя устройства. */
class UpnpTextTest {

    @Test
    fun safeLocation_private_http_only() {
        assertEquals(
            "http://192.168.1.107:8200/rootDesc.xml",
            UpnpText.safeLocation("http://192.168.1.107:8200/rootDesc.xml")
        )
        assertEquals("http://10.0.0.1/d.xml", UpnpText.safeLocation("  http://10.0.0.1/d.xml "))
        assertEquals("http://172.16.5.4/d", UpnpText.safeLocation("http://172.16.5.4/d"))
        assertEquals("http://172.31.0.9/d", UpnpText.safeLocation("http://172.31.0.9/d"))
        // Не http, не приватный адрес, не IPv4 — не подходит.
        assertNull(UpnpText.safeLocation("https://192.168.1.1/d"))
        assertNull(UpnpText.safeLocation("http://8.8.8.8/d"))
        assertNull(UpnpText.safeLocation("http://172.32.0.1/d"))
        assertNull(UpnpText.safeLocation("http://localhost/d"))
        assertNull(UpnpText.safeLocation("http://[fe80::1]/d"))
        assertNull(UpnpText.safeLocation("http://192.168.1.256/d"))
        assertNull(UpnpText.safeLocation("http://192.168.1.107/d\nX: y"))
        assertNull(UpnpText.safeLocation(""))
        assertNull(UpnpText.safeLocation("http://192.168.1.1abc/d"))
        assertNull(UpnpText.safeLocation("http://192.168.-1.1/d"))
    }

    @Test
    fun port_default_and_explicit() {
        assertEquals(80, UpnpText.port(URI("http://192.168.1.1/d.xml")))
        assertEquals(8200, UpnpText.port(URI("http://192.168.1.1:8200/d.xml")))
    }

    @Test
    fun request_path_query_and_host() {
        assertEquals(
            "GET /rootDesc.xml HTTP/1.0\r\nHost: 192.168.1.107\r\nConnection: close\r\n\r\n",
            UpnpText.request(URI("http://192.168.1.107/rootDesc.xml"))
        )
        // Порт и строка запроса сохраняются, без пути — «/».
        assertEquals(
            "GET /?x=1 HTTP/1.0\r\nHost: 192.168.1.107:8200\r\nConnection: close\r\n\r\n",
            UpnpText.request(URI("http://192.168.1.107:8200/?x=1"))
        )
        assertEquals(
            "GET /d HTTP/1.0\r\nHost: 10.0.0.2\r\nConnection: close\r\n\r\n",
            UpnpText.request(URI("http://10.0.0.2/d"))
        )
    }

    @Test
    fun body_strips_headers() {
        val resp = "HTTP/1.0 200 OK\r\nContent-Type: text/xml\r\n\r\n<root><friendlyName>NAS</friendlyName></root>"
        assertEquals("<root><friendlyName>NAS</friendlyName></root>", UpnpText.body(resp))
        assertEquals("", UpnpText.body("HTTP/1.0 200 OK\r\n\r\n"))
        // Без заголовков (ответ неполный) тела нет.
        assertEquals("", UpnpText.body("<root/>"))
        assertEquals("<root/>", UpnpText.body("HTTP/1.0 200 OK\n\n<root/>"))
    }

    @Test
    fun friendlyName_trims_and_limits() {
        assertEquals("NAS-5F-07-63", UpnpText.friendlyName("<root>\n  <friendlyName>\n NAS-5F-07-63 \n</friendlyName></root>"))
        assertEquals("", UpnpText.friendlyName("<root><deviceType>x</deviceType></root>"))
        assertEquals("", UpnpText.friendlyName(""))
        val long = "a".repeat(120)
        assertEquals(64, UpnpText.friendlyName("<friendlyName>$long</friendlyName>").length)
    }

    @Test
    fun body_and_friendlyName_together() {
        val resp = "HTTP/1.1 200 OK\r\n\r\n<root><friendlyName>Приставка</friendlyName></root>"
        assertEquals("Приставка", UpnpText.friendlyName(UpnpText.body(resp)))
    }
}
