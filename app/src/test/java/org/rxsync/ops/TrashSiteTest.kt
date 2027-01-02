package org.rxsync.ops

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.rxsync.data.Access
import org.rxsync.data.Direction
import org.rxsync.data.Profile
import org.rxsync.data.Protocol

/** Папка корзины профиля на сервере и папка даты для «резервной папки» rsync. */
class TrashSiteTest {

    private val date = "31-12-2026"

    @Test
    fun daemon_backup_dir_in_destination_folder() {
        val p = Profile("p1")
        p.direction = Direction.TO_SERVER
        p.protocol = Protocol.DAEMON
        p.access = Access.FTPS
        p.destination = "/module/sub"
        assertEquals("/sub/.rxsync-trash/$date/Docs", TrashSite.serverBackupDir(p, "/module/sub/Docs", date))
        p.destination = "/module"
        assertEquals("/.rxsync-trash/$date/Docs", TrashSite.serverBackupDir(p, "/module/Docs", date))
    }

    @Test
    fun ssh_backup_dir_in_destination_folder() {
        val p = Profile("p1")
        p.direction = Direction.TO_SERVER
        p.protocol = Protocol.SSH
        p.access = Access.SFTP
        p.sshRoot = "/"
        p.rsyncSshRoot = "/"
        p.destination = "/backup"
        assertEquals("/backup/.rxsync-trash/$date/Docs", TrashSite.serverBackupDir(p, "/backup/Docs", date))
    }

    @Test
    fun ssh_backup_dir_below_rsync_root() {
        val p = Profile("p1")
        p.direction = Direction.TO_SERVER
        p.protocol = Protocol.SSH
        p.access = Access.SFTP
        p.sshRoot = "/home/u/data"
        p.rsyncSshRoot = "/home/u"
        p.destination = "/Backup"
        assertEquals(
            "/data/Backup/.rxsync-trash/$date/Docs",
            TrashSite.serverBackupDir(p, "/home/u/data/Backup/Docs", date)
        )
        assertNull(TrashSite.serverBackupDir(p, "/etc/Docs", date))
    }

    @Test
    fun server_root_is_profile_folder() {
        val p = Profile("p1")
        p.direction = Direction.TO_SERVER
        p.access = Access.FTPS
        p.destination = "/backup/Docs"
        assertEquals("/backup/Docs", TrashSite.serverRootOf(p))

        p.direction = Direction.FROM_SERVER
        p.sources = listOf("/data/photos")
        assertEquals("/data/photos", TrashSite.serverRootOf(p))

        p.sources = listOf("/data/photos", "/data/docs")
        assertEquals("/data", TrashSite.serverRootOf(p))

        p.sources = listOf("/a", "/b")
        assertEquals("/", TrashSite.serverRootOf(p))
    }

    @Test
    fun server_root_sftp_uses_path_root() {
        val p = Profile("p1")
        p.direction = Direction.TO_SERVER
        p.access = Access.SFTP
        p.sshRoot = "/srv/data"
        p.destination = "/backup"
        assertEquals("/srv/data/backup", TrashSite.serverRootOf(p))
        p.sources = listOf("/in", "/in/sub")
        p.direction = Direction.FROM_SERVER
        assertEquals("/srv/data/in", TrashSite.serverRootOf(p))
    }

    @Test
    fun server_root_explicit_folder_wins() {
        val p = Profile("p1")
        p.direction = Direction.TO_SERVER
        p.access = Access.FTP
        p.destination = "/backup"
        p.trashDir = "/trash"
        assertEquals("/trash", TrashSite.serverRootOf(p))
        p.trashDir = "/"
        assertEquals("/", TrashSite.serverRootOf(p))
        p.access = Access.SFTP
        p.sshRoot = "/srv/data"
        assertEquals("/srv/data", TrashSite.serverRootOf(p))
    }

    @Test
    fun no_server_root_without_path_or_for_local() {
        val p = Profile("p1")
        p.direction = Direction.TO_SERVER
        p.access = Access.FTPS
        assertNull(TrashSite.serverRootOf(p))
        p.direction = Direction.LOCAL
        p.destination = "/x"
        assertNull(TrashSite.serverRootOf(p))
    }

    @Test
    fun backup_dir_none_when_destination_outside_trash() {
        val p = Profile("p1")
        p.direction = Direction.TO_SERVER
        p.protocol = Protocol.DAEMON
        p.access = Access.FTPS
        p.destination = "/module/data"
        p.trashDir = "/other"
        assertNull(TrashSite.serverBackupDir(p, "/module/data/Docs", date))
    }
}
