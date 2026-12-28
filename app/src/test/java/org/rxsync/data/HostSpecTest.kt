package org.rxsync.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Адрес сервера: IPv6-литерал для rsync — в квадратных скобках, для подключений — без них. */
class HostSpecTest {

    @Test
    fun ipv4AndNamesStayAsIs() {
        assertEquals("192.168.1.107", HostSpec.rsync("192.168.1.107"))
        assertEquals("nas.local", HostSpec.rsync("nas.local"))
        assertEquals("192.168.1.107", HostSpec.bare("192.168.1.107"))
    }

    @Test
    fun ipv6IsBracketedForRsync() {
        assertEquals("[2a03:d9c0:2000::d6]", HostSpec.rsync("2a03:d9c0:2000::d6"))
        assertEquals("[::1]", HostSpec.rsync("::1"))
        assertEquals("[fe80::1%wlan0]", HostSpec.rsync("fe80::1%wlan0"))
    }

    @Test
    fun spacesAndBracketsAreStripped() {
        assertEquals("2a03:d9c0:2000::d6", HostSpec.bare(" 2a03:d9c0:2000::d6 "))
        assertEquals("2a03:d9c0:2000::d6", HostSpec.bare("[2a03:d9c0:2000::d6]"))
        assertEquals("[2a03:d9c0:2000::d6]", HostSpec.rsync("[2a03:d9c0:2000::d6]"))
        assertEquals("nas.local", HostSpec.bare("[nas.local]"))
        assertEquals("nas.local", HostSpec.rsync("[nas.local]"))
    }
}
