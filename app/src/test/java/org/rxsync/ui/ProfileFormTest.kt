package org.rxsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rxsync.data.Direction
import org.rxsync.data.ProfileSlot

/** Правила формы профиля: направление в спиннере, шифрование, пароль SSH, поля ввода. */
class ProfileFormTest {

    @Test
    fun dirPos_plain() {
        assertEquals(0, ProfileForm.dirPos(false, Direction.TO_SERVER))
        assertEquals(1, ProfileForm.dirPos(false, Direction.FROM_SERVER))
        assertEquals(2, ProfileForm.dirPos(false, Direction.LOCAL))
        // Незнакомое направление — как «на сервер».
        assertEquals(0, ProfileForm.dirPos(false, "что-то"))
    }

    @Test
    fun dirPos_follower_has_no_from_server() {
        assertEquals(0, ProfileForm.dirPos(true, Direction.TO_SERVER))
        assertEquals(0, ProfileForm.dirPos(true, Direction.FROM_SERVER))
        assertEquals(1, ProfileForm.dirPos(true, Direction.LOCAL))
    }

    @Test
    fun dirAt_plain() {
        assertEquals(Direction.TO_SERVER, ProfileForm.dirAt(false, 0))
        assertEquals(Direction.FROM_SERVER, ProfileForm.dirAt(false, 1))
        assertEquals(Direction.LOCAL, ProfileForm.dirAt(false, 2))
        assertEquals(Direction.TO_SERVER, ProfileForm.dirAt(false, 99))
    }

    @Test
    fun dirAt_follower() {
        assertEquals(Direction.TO_SERVER, ProfileForm.dirAt(true, 0))
        assertEquals(Direction.LOCAL, ProfileForm.dirAt(true, 1))
        assertEquals(Direction.TO_SERVER, ProfileForm.dirAt(true, 2))
    }

    @Test
    fun dirPos_and_dirAt_roundTrip() {
        for (follower in listOf(false, true)) {
            for (dir in listOf(Direction.TO_SERVER, Direction.LOCAL)) {
                assertEquals(dir, ProfileForm.dirAt(follower, ProfileForm.dirPos(follower, dir)))
            }
        }
        assertEquals(Direction.FROM_SERVER, ProfileForm.dirAt(false, ProfileForm.dirPos(false, Direction.FROM_SERVER)))
    }

    @Test
    fun encryptAllowed_rules() {
        // Связанный профиль шифрует всегда.
        assertTrue(ProfileForm.encryptAllowed(true, false, Direction.LOCAL))
        assertTrue(ProfileForm.encryptAllowed(true, false, Direction.TO_SERVER))
        assertTrue(ProfileForm.encryptAllowed(true, false, Direction.FROM_SERVER))
        // У ведущего шифрует связанный, сам ведущий — нет.
        assertFalse(ProfileForm.encryptAllowed(false, true, Direction.LOCAL))
        assertFalse(ProfileForm.encryptAllowed(false, true, Direction.TO_SERVER))
        // Одиночный профиль — кроме направления «с сервера».
        assertTrue(ProfileForm.encryptAllowed(false, false, Direction.TO_SERVER))
        assertTrue(ProfileForm.encryptAllowed(false, false, Direction.LOCAL))
        assertFalse(ProfileForm.encryptAllowed(false, false, Direction.FROM_SERVER))
    }

    @Test
    fun usesSshPassword_browse_sftp() {
        // SFTP-обзор по паролю — да.
        assertTrue(ProfileForm.usesSshPassword(true, true, false, true, false))
        // SFTP-обзор по ключу, rsync через SSH не выбран — нет.
        assertFalse(ProfileForm.usesSshPassword(true, false, false, false, false))
        // SFTP-обзор по ключу, но rsync через SSH берёт вход обзора — нет.
        assertFalse(ProfileForm.usesSshPassword(true, false, true, true, true))
        // SFTP-обзор не используется (FTP), а вход по паролю отмечен в невидимом блоке — нет.
        assertFalse(ProfileForm.usesSshPassword(false, true, false, true, true))
    }

    @Test
    fun usesSshPassword_rsync_over_ssh() {
        // rsync через SSH по паролю, вход обзора не берётся.
        assertTrue(ProfileForm.usesSshPassword(true, false, true, false, true))
        // rsync через SSH по ключу.
        assertFalse(ProfileForm.usesSshPassword(true, false, true, false, false))
        // rsync-демон: выход rsync через SSH не считается.
        assertFalse(ProfileForm.usesSshPassword(true, false, false, false, true))
    }

    @Test
    fun options_split_by_space() {
        assertEquals(listOf("--delete", "-v"), ProfileForm.options("--delete -v"))
        assertEquals(listOf("--delete"), ProfileForm.options("  --delete   "))
        assertEquals(emptyList<String>(), ProfileForm.options(""))
        assertEquals(emptyList<String>(), ProfileForm.options("   "))
        // Пустые куски между пробелами пропускаются, порядок сохраняется.
        assertEquals(listOf("a", "b"), ProfileForm.options("a  b"))
    }

    @Test
    fun sources_one_per_line() {
        assertEquals(listOf("/sdcard/a", "/sdcard/b"), ProfileForm.sources(" /sdcard/a \n/sdcard/b\n"))
        assertEquals(emptyList<String>(), ProfileForm.sources(""))
        assertEquals(emptyList<String>(), ProfileForm.sources("  \n \n"))
    }

    @Test
    fun sshRsyncPath_default() {
        assertEquals("rsync", ProfileForm.sshRsyncPath(""))
        assertEquals("/usr/bin/rsync", ProfileForm.sshRsyncPath("/usr/bin/rsync"))
    }

    @Test
    fun ftpFingerprint_kept_for_same_server() {
        val old = ProfileSlot(host = "nas.local", port = 873, ftpPort = 21, ftpsPort = 990)
        val same = old.copy(ftpUser = "user")
        assertEquals("AA:BB", ProfileForm.ftpFingerprint(old, same, "AA:BB"))
    }

    @Test
    fun ftpFingerprint_reset_on_other_server() {
        val old = ProfileSlot(host = "nas.local", port = 873, ftpPort = 21, ftpsPort = 990)
        assertEquals("", ProfileForm.ftpFingerprint(old, old.copy(host = "other"), "AA:BB"))
        assertEquals("", ProfileForm.ftpFingerprint(old, old.copy(port = 874), "AA:BB"))
        assertEquals("", ProfileForm.ftpFingerprint(old, old.copy(ftpPort = 2121), "AA:BB"))
        assertEquals("", ProfileForm.ftpFingerprint(old, old.copy(ftpsPort = 2121), "AA:BB"))
    }
}
