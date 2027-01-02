package org.rxsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rxsync.ui.ProfileVisibility.ACCESS_FTP
import org.rxsync.ui.ProfileVisibility.ACCESS_FTPS
import org.rxsync.ui.ProfileVisibility.ACCESS_RSYNC
import org.rxsync.ui.ProfileVisibility.ACCESS_SFTP
import org.rxsync.ui.ProfileVisibility.PROTO_DAEMON
import org.rxsync.ui.ProfileVisibility.PROTO_SSH
import org.rxsync.ui.ProfileVisibility.Phrase
import org.rxsync.ui.ProfileVisibility.SchedNote

/** Видимость блоков и подсказки редактора профиля. */
class ProfileVisibilityTest {

    @Test
    fun plan_local_direction_hides_server_blocks() {
        val p = ProfileVisibility.plan(
            serverVisible = false, access = ACCESS_SFTP, protocolPos = PROTO_SSH,
            rsshLoginChecked = false, rsshAuthChecked = false
        )
        assertFalse(p.ftpAuth)
        assertFalse(p.ftpCert)
        assertFalse(p.ftpCompatTip)
        assertFalse(p.ftpPlainNote)
        assertFalse(p.sshBlock)
        assertFalse(p.protocolBlock)
        assertFalse(p.rsyncAuthBlock)
        assertFalse(p.rsshBlock)
        assertFalse(p.advanced)
        assertFalse(p.trashDir)
        assertFalse(p.sshRoot)
        assertFalse(p.rsshRoot)
        assertFalse(p.remoteRsync)
        // Галочки «взять из обзора» зависят только от типа доступа.
        assertTrue(p.browseChecks)
        assertTrue(p.rsshLogin)
        assertTrue(p.rsshAuth)
        assertTrue(p.rsshHostKey)
    }

    @Test
    fun plan_ftp_and_ftps_show_only_ftp_block() {
        val ftp = ProfileVisibility.plan(true, ACCESS_FTP, PROTO_DAEMON, false, false)
        assertTrue(ftp.ftpAuth)
        assertFalse(ftp.ftpCert)
        assertFalse(ftp.ftpCompatTip)
        assertTrue(ftp.ftpPlainNote)
        assertFalse(ftp.sshBlock)
        assertTrue(ftp.protocolBlock)
        assertTrue(ftp.rsyncAuthBlock)
        assertFalse(ftp.rsshBlock)
        // Спойлер опытных настроек виден и в LAN, и у FTP/FTPS: в нём папка корзины.
        assertTrue(ftp.advanced)
        assertTrue(ftp.trashDir)

        val ftps = ProfileVisibility.plan(true, ACCESS_FTPS, PROTO_DAEMON, false, false)
        assertTrue(ftps.ftpAuth)
        assertTrue(ftps.ftpCert)
        assertTrue(ftps.ftpCompatTip)
        assertFalse(ftps.ftpPlainNote)
        assertTrue(ftps.advanced)
        assertTrue(ftps.trashDir)
    }

    @Test
    fun plan_sftp_daemon_shows_ssh_block_and_roots() {
        val p = ProfileVisibility.plan(true, ACCESS_SFTP, PROTO_DAEMON, false, false)
        assertFalse(p.ftpAuth)
        assertTrue(p.sshBlock)
        assertTrue(p.rsyncAuthBlock)
        assertFalse(p.rsshBlock)
        assertTrue(p.advanced)
        assertTrue(p.sshRoot)
        assertFalse(p.rsshRoot)
        assertFalse(p.remoteRsync)
        assertTrue(p.browseChecks)
    }

    @Test
    fun plan_sftp_ssh_checks_hide_blocks_and_root() {
        // Галочки не стоят: свой логин, свой вход, свой корень путей.
        val own = ProfileVisibility.plan(true, ACCESS_SFTP, PROTO_SSH, false, false)
        assertTrue(own.rsshBlock)
        assertFalse(own.rsyncAuthBlock)
        assertTrue(own.advanced)
        assertTrue(own.sshRoot)
        assertTrue(own.rsshRoot)
        assertTrue(own.remoteRsync)
        assertTrue(own.rsshLogin)
        assertTrue(own.rsshAuth)
        assertTrue(own.rsshHostKey)

        // Взят логин из обзора: блок логина и доверие ключу скрыты, корень путей остаётся.
        val login = ProfileVisibility.plan(true, ACCESS_SFTP, PROTO_SSH, true, false)
        assertFalse(login.rsshLogin)
        assertTrue(login.rsshAuth)
        assertFalse(login.rsshHostKey)
        assertTrue(login.rsshRoot)

        // Взят вход из обзора: блок входа скрыт, корень остаётся.
        val auth = ProfileVisibility.plan(true, ACCESS_SFTP, PROTO_SSH, false, true)
        assertTrue(auth.rsshLogin)
        assertFalse(auth.rsshAuth)
        assertTrue(auth.rsshHostKey)
        assertTrue(auth.rsshRoot)

        // Взяты оба: это то же подключение, отдельный корень не нужен.
        val same = ProfileVisibility.plan(true, ACCESS_SFTP, PROTO_SSH, true, true)
        assertFalse(same.rsshLogin)
        assertFalse(same.rsshAuth)
        assertFalse(same.rsshHostKey)
        assertFalse(same.rsshRoot)
        assertTrue(same.remoteRsync)
    }

    @Test
    fun plan_ssh_rsync_without_sftp_ignores_checkboxes() {
        val p = ProfileVisibility.plan(true, ACCESS_FTP, PROTO_SSH, true, true)
        assertTrue(p.ftpAuth)
        assertFalse(p.sshBlock)
        assertTrue(p.rsshBlock)
        assertFalse(p.browseChecks)
        // Галочки без SFTP ничего не скрывают.
        assertTrue(p.rsshLogin)
        assertTrue(p.rsshAuth)
        assertTrue(p.rsshRoot)
        assertTrue(p.remoteRsync)
        assertFalse(p.sshRoot)
    }

    @Test
    fun plan_rsync_daemon_shows_only_daemon_fields() {
        // Тип доступа «Rsync (демон)»: FTP- и SSH-поля, протокол скрыты; в «Дополнительно» — папка корзины.
        val p = ProfileVisibility.plan(true, ACCESS_RSYNC, PROTO_SSH, true, true)
        assertFalse(p.ftpAuth)
        assertFalse(p.ftpCert)
        assertFalse(p.ftpCompatTip)
        assertFalse(p.ftpPlainNote)
        assertFalse(p.sshBlock)
        assertFalse(p.protocolBlock)
        assertTrue(p.rsyncAuthBlock)
        assertFalse(p.rsshBlock)
        assertFalse(p.browseChecks)
        assertTrue(p.advanced)
        assertTrue(p.trashDir)
        assertFalse(p.sshRoot)
        assertFalse(p.rsshRoot)
        assertFalse(p.remoteRsync)
    }

    @Test
    fun sshPassNote_only_internet_sftp_password() {
        assertTrue(ProfileVisibility.sshPassNote(true, ACCESS_SFTP, 1))
        assertFalse(ProfileVisibility.sshPassNote(false, ACCESS_SFTP, 1))
        assertFalse(ProfileVisibility.sshPassNote(true, ACCESS_SFTP, 0))
        assertFalse(ProfileVisibility.sshPassNote(true, ACCESS_FTPS, 1))
    }

    @Test
    fun rsshPassNote_respects_browse_auth() {
        // Вход взят из SFTP-обзора — пароль относится к обзору, своего напоминания нет.
        assertFalse(ProfileVisibility.rsshPassNote(true, ACCESS_SFTP, 1, true))
        assertTrue(ProfileVisibility.rsshPassNote(true, ACCESS_FTPS, 1, false))
        assertTrue(ProfileVisibility.rsshPassNote(true, ACCESS_SFTP, 1, false))
        assertFalse(ProfileVisibility.rsshPassNote(true, ACCESS_SFTP, 0, true))
        assertFalse(ProfileVisibility.rsshPassNote(false, ACCESS_FTPS, 1, false))
    }

    @Test
    fun byKey_and_rsyncAnonymous() {
        assertTrue(ProfileVisibility.byKey(0))
        assertFalse(ProfileVisibility.byKey(1))
        assertFalse(ProfileVisibility.rsyncAnonymous(0))
        assertTrue(ProfileVisibility.rsyncAnonymous(1))
    }

    @Test
    fun scheduleUi_and_notes() {
        val ui = ProfileVisibility.scheduleUi(follower = true, enabled = true, own = true)
        assertTrue(ui.afterLeader)
        assertTrue(ui.modeGroup)
        assertTrue(ui.ownBlock)
        val off = ProfileVisibility.scheduleUi(follower = false, enabled = false, own = true)
        assertFalse(off.afterLeader)
        assertFalse(off.modeGroup)
        assertFalse(off.ownBlock)

        // У ведомого с выключенным расписанием — строка про «после ведущего».
        assertEquals(
            SchedNote.LINKED_AFTER,
            ProfileVisibility.scheduleNote(true, false, false, afterLeader = true, generalEnabled = true)
        )
        assertEquals(
            SchedNote.LINKED_OFF,
            ProfileVisibility.scheduleNote(true, false, false, afterLeader = false, generalEnabled = true)
        )
        assertEquals(
            SchedNote.OFF,
            ProfileVisibility.scheduleNote(false, false, false, afterLeader = false, generalEnabled = true)
        )
        assertEquals(
            SchedNote.OWN,
            ProfileVisibility.scheduleNote(true, true, true, afterLeader = true, generalEnabled = false)
        )
        assertEquals(
            SchedNote.GENERAL_OFF,
            ProfileVisibility.scheduleNote(false, true, false, afterLeader = false, generalEnabled = false)
        )
        assertEquals(
            SchedNote.GENERAL,
            ProfileVisibility.scheduleNote(false, true, false, afterLeader = false, generalEnabled = true)
        )
    }

    @Test
    fun passPhrase_none_kept_set() {
        assertEquals(Phrase.NONE, ProfileVisibility.passPhrase(null, "••••••••"))
        assertEquals(Phrase.NONE, ProfileVisibility.passPhrase("", "••••••••"))
        assertEquals(Phrase.KEPT, ProfileVisibility.passPhrase("••••••••", "••••••••"))
        assertEquals(Phrase.SET, ProfileVisibility.passPhrase("secret", "••••••••"))
    }
}
