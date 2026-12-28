package org.rxsync.net

import org.junit.Assert.assertEquals
import org.junit.Test

/** Чистые функции путей SftpLs: parentOf и join. */
class SftpLsPathTest {

    @Test
    fun parentOf() {
        assertEquals("/", SftpLs.parentOf(null))
        assertEquals("/", SftpLs.parentOf(""))
        assertEquals("/", SftpLs.parentOf("/"))
        assertEquals("/", SftpLs.parentOf("//"))
        assertEquals("/", SftpLs.parentOf("/photos"))
        assertEquals("/photos", SftpLs.parentOf("/photos/2026"))
        assertEquals("/photos", SftpLs.parentOf("/photos/2026/"))
        assertEquals("/", SftpLs.parentOf("/photos/"))
    }

    @Test
    fun join() {
        assertEquals("/name", SftpLs.join(null, "name"))
        assertEquals("/name", SftpLs.join("", "name"))
        assertEquals("/base/name", SftpLs.join("/base", "name"))
        assertEquals("/base/name", SftpLs.join("/base/", "name"))
    }
}
