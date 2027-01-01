package org.rxsync.ops

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.rxsync.data.Access
import org.rxsync.data.Direction
import org.rxsync.data.Profile
import org.rxsync.data.Protocol

/** Папка даты для «резервной папки» rsync: от корня модуля у демона и от корня подключения у SSH. */
class TrashSiteTest {

    private val date = "31-12-2026"

    @Test
    fun daemon_backup_dir_from_module_root() {
        val p = Profile("p1")
        p.direction = Direction.TO_SERVER
        p.protocol = Protocol.DAEMON
        p.access = Access.FTPS
        assertEquals("/.rxsync-trash/$date/sub", TrashSite.serverBackupDir(p, "/module/sub", date))
        assertEquals("/.rxsync-trash/$date", TrashSite.serverBackupDir(p, "/module", date))
    }

    @Test
    fun ssh_backup_dir_from_rsync_root() {
        val p = Profile("p1")
        p.direction = Direction.TO_SERVER
        p.protocol = Protocol.SSH
        p.access = Access.SFTP
        p.sshRoot = "/"
        p.rsyncSshRoot = "/"
        assertEquals("/.rxsync-trash/$date/backup/Docs", TrashSite.serverBackupDir(p, "/backup/Docs", date))
    }

    @Test
    fun ssh_backup_dir_inside_rsync_root() {
        val p = Profile("p1")
        p.direction = Direction.TO_SERVER
        p.protocol = Protocol.SSH
        p.access = Access.SFTP
        p.sshRoot = "/home/u/data"
        p.rsyncSshRoot = "/home/u"
        assertEquals(
            "/data/.rxsync-trash/$date/Backup/Docs",
            TrashSite.serverBackupDir(p, "/home/u/data/Backup/Docs", date)
        )
        assertNull(TrashSite.serverBackupDir(p, "/etc/Docs", date))
    }
}
