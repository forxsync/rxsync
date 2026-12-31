package org.rxsync.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Пути SSH-подключения: корень путей («Корень путей (SFTP-обзор)») и перевод путей
 * между окном обзора и сервером.
 */
class SshPathsTest {

    @Test
    fun normalize_collapses_and_roots() {
        assertEquals("/", SshPaths.normalize(""))
        assertEquals("/srv/data", SshPaths.normalize("srv//data/"))
        assertEquals("/srv/data", SshPaths.normalize("/srv/./data"))
        assertEquals("/srv", SshPaths.normalize("/srv/data/.."))
    }

    @Test
    fun browseToSftp_empty_is_home_or_root() {
        // Корень «/»: пустой путь — домашний каталог пользователя, как и раньше.
        assertEquals("", SshPaths.browseToSftp("/", ""))
        // Свой корень: пустой путь — сам корень, окно показывает его как «/».
        assertEquals("/tmp/rxsftp", SshPaths.browseToSftp("/tmp/rxsftp", ""))
    }

    @Test
    fun browseToSftp_adds_root() {
        assertEquals("/tmp/rxsftp", SshPaths.browseToSftp("/tmp/rxsftp", "/"))
        assertEquals("/tmp/rxsftp/dest", SshPaths.browseToSftp("/tmp/rxsftp", "/dest"))
        assertEquals("/tmp/rxsftp/dest/sub/f.txt", SshPaths.browseToSftp("/tmp/rxsftp", "/dest/sub/f.txt"))
        assertEquals("/tmp/rxsftp", SshPaths.browseToSftp("/tmp/rxsftp/", "/"))
    }

    @Test
    fun browseToSftp_without_root_keeps_path() {
        assertEquals("/dest", SshPaths.browseToSftp("/", "/dest"))
        assertEquals("", SshPaths.browseToSftp("/", ""))
    }

    @Test
    fun canonicalToBrowse_strips_root() {
        assertEquals("/", SshPaths.canonicalToBrowse("/tmp/rxsftp", "/tmp/rxsftp"))
        assertEquals("/dest", SshPaths.canonicalToBrowse("/tmp/rxsftp", "/tmp/rxsftp/dest"))
        assertEquals("/", SshPaths.canonicalToBrowse("/tmp/rxsftp", "/tmp"))
        assertEquals("/dest", SshPaths.canonicalToBrowse("/", "/dest"))
    }

    @Test
    fun window_and_server_paths_round_trip() {
        val root = "/tmp/rxsftp"
        for (browse in listOf("/", "/dest", "/dest/sub/f.txt")) {
            val server = SshPaths.browseToSftp(root, browse)
            assertEquals(browse, SshPaths.canonicalToBrowse(root, server))
        }
    }

    @Test
    fun child_appends_name() {
        assertEquals("/tmp/rxsftp/dest/f2", SshPaths.child("/tmp/rxsftp/dest", "f2"))
        assertEquals("/f2", SshPaths.child("/", "f2"))
    }
}
