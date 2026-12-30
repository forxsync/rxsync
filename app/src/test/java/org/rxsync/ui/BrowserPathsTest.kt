package org.rxsync.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import org.rxsync.data.Access
import org.rxsync.data.Profile

/**
 * Пути окна обзора и пути на сервере: «Корень путей (SFTP-обзор)» добавляется к пути
 * при обращении к SFTP (обзор, новая папка, отметки и операции) и убирается при показе.
 */
class BrowserPathsTest {

    private fun profile(access: String, root: String = "/") =
        Profile(id = "p", access = access, sshRoot = root)

    @Test
    fun sftp_toServer_adds_root_and_toWindow_strips_it() {
        val p = profile(Access.SFTP, "/tmp/rxsftp")
        assertEquals("/tmp/rxsftp/dest", BrowserLoader.toServer(p, false, "/dest"))
        assertEquals("/dest", BrowserLoader.toWindow(p, false, "/tmp/rxsftp/dest"))
        assertEquals("/tmp/rxsftp", BrowserLoader.toServer(p, false, "/"))
        assertEquals("/", BrowserLoader.toWindow(p, false, "/tmp/rxsftp"))
    }

    @Test
    fun sftp_without_root_keeps_paths() {
        val p = profile(Access.SFTP)
        assertEquals("/dest/f.txt", BrowserLoader.toServer(p, false, "/dest/f.txt"))
        assertEquals("/dest/f.txt", BrowserLoader.toWindow(p, false, "/dest/f.txt"))
    }

    @Test
    fun device_side_paths_unchanged() {
        val p = profile(Access.SFTP, "/tmp/rxsftp")
        assertEquals("/storage/emulated/0/rx_src", BrowserLoader.toServer(p, true, "/storage/emulated/0/rx_src"))
        assertEquals("/storage/emulated/0/rx_src", BrowserLoader.toWindow(p, true, "/storage/emulated/0/rx_src"))
    }

    @Test
    fun other_access_paths_unchanged() {
        val p = profile(Access.FTP, "/tmp/rxsftp")
        assertEquals("/subdir", BrowserLoader.toServer(p, false, "/subdir"))
        assertEquals("/subdir", BrowserLoader.toWindow(p, false, "/subdir"))
    }
}
