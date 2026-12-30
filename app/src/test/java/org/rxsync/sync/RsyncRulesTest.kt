package org.rxsync.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.rxsync.data.Direction
import org.rxsync.data.Profile
import org.rxsync.data.Protocol
import org.rxsync.data.RsyncAuth
import org.rxsync.data.SshAuth

/** Правила заполненности профиля: первая проблема по порядку, null — всё готово. */
class RsyncRulesTest {

    private fun profile(block: Profile.() -> Unit = {}): Profile =
        Profile("p1").apply(block)

    private fun avail(
        hasRsyncPassword: Boolean = false,
        hasEncKey: Boolean = false,
        hasEncPassword: Boolean = false,
        hasSshPassword: Boolean = false,
        hasSshKey: Boolean = false
    ) = RsyncRules.Availability(hasRsyncPassword, hasEncKey, hasEncPassword, hasSshPassword, hasSshKey)

    @Test
    fun readyLocalProfileHasNoProblem() {
        val p = profile {
            direction = Direction.LOCAL
            sources = listOf("/storage/emulated/0/Download")
            destination = "/storage/emulated/0/Backup"
        }
        assertNull(RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun emptySourcesReportNoSource() {
        val p = profile { direction = Direction.LOCAL }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.NO_SOURCE), RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun followerWithMissingLeaderReportsFollowerDest() {
        val p = profile { linkLeaderId = "gone" }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.FOLLOWER_DEST), RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun noSourceWinsOverNoDestAndNoHost() {
        val p = profile { direction = Direction.TO_SERVER }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.NO_SOURCE), RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun blankDestinationReportsNoDest() {
        val p = profile {
            direction = Direction.LOCAL
            sources = listOf("/a")
        }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.NO_DEST), RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun noDestWinsOverNoHost() {
        val p = profile {
            direction = Direction.TO_SERVER
            sources = listOf("/a")
        }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.NO_DEST), RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun remoteProfileWithoutHostReportsNoHost() {
        val p = profile {
            direction = Direction.TO_SERVER
            sources = listOf("/a")
            destination = "/b"
        }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.NO_HOST), RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun daemonLoginWithoutPasswordReportsNoRsyncPass() {
        val p = profile {
            direction = Direction.TO_SERVER
            host = "h"
            sources = listOf("/a")
            destination = "/b"
        }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.NO_RSYNC_PASS), RsyncRules.firstProblem(p, avail()))
        assertNull(RsyncRules.firstProblem(p, avail(hasRsyncPassword = true)))
    }

    @Test
    fun anonymousDaemonSkipsPasswordCheck() {
        val p = profile {
            direction = Direction.TO_SERVER
            host = "h"
            rsyncAuth = RsyncAuth.ANONYMOUS
            sources = listOf("/a")
            destination = "/b"
        }
        assertNull(RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun localSourceWithoutLeadingSlashReportsSourceSlash() {
        val p = profile {
            direction = Direction.LOCAL
            sources = listOf("Download")
            destination = "/b"
        }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.SOURCE_SLASH), RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun localDestinationWithoutLeadingSlashReportsDestSlash() {
        val p = profile {
            direction = Direction.LOCAL
            sources = listOf("/a")
            destination = "Backup"
        }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.DEST_SLASH), RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun fromServerAllowsRelativeSourceButChecksDestination() {
        val p = profile {
            direction = Direction.FROM_SERVER
            host = "h"
            rsyncAuth = RsyncAuth.ANONYMOUS
            sources = listOf("share/dir")
            destination = "Backup"
        }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.DEST_SLASH), RsyncRules.firstProblem(p, avail()))
        p.destination = "/b"
        assertNull(RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun sourceWithoutNameReportsSourceName() {
        val p = profile {
            direction = Direction.LOCAL
            sources = listOf("/")
            destination = "/b"
        }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.SOURCE_NAME), RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun localRootSourceToServerAlsoReportsSourceName() {
        val p = profile {
            direction = Direction.TO_SERVER
            host = "h"
            rsyncAuth = RsyncAuth.ANONYMOUS
            sources = listOf("/")
            destination = "/b"
        }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.SOURCE_NAME), RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun fromServerRootSourceOverSshIsAllowed() {
        val p = profile {
            direction = Direction.FROM_SERVER
            host = "h"
            protocol = Protocol.SSH
            rsyncSshUser = "u"
            rsyncSshKeyId = "k1"
            sources = listOf("/")
            destination = "/b"
        }
        assertNull(RsyncRules.firstProblem(p, avail(hasSshKey = true)))
    }

    @Test
    fun fromServerRootSourceOverSshOutsideRootReportsPathOutside() {
        val p = profile {
            direction = Direction.FROM_SERVER
            host = "h"
            protocol = Protocol.SSH
            rsyncSshUser = "u"
            rsyncSshKeyId = "k1"
            rsyncSshRoot = "/home/user"
            sources = listOf("/")
            destination = "/b"
        }
        assertEquals(
            RsyncRules.Problem(RsyncRules.Error.PATH_OUTSIDE, "/"),
            RsyncRules.firstProblem(p, avail(hasSshKey = true))
        )
    }

    @Test
    fun daemonRootSourceReportsNoModule() {
        val p = profile {
            direction = Direction.FROM_SERVER
            host = "h"
            protocol = Protocol.DAEMON
            rsyncAuth = RsyncAuth.ANONYMOUS
            sources = listOf("/")
            destination = "/b"
        }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.NO_MODULE), RsyncRules.firstProblem(p, avail()))
        p.sources = listOf("ro")
        assertNull(RsyncRules.firstProblem(p, avail()))
        p.sources = listOf("ro/sub")
        assertNull(RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun encryptionFromServerReportsEncryptDirection() {
        val p = profile {
            direction = Direction.FROM_SERVER
            host = "h"
            rsyncAuth = RsyncAuth.ANONYMOUS
            sources = listOf("/a")
            destination = "/b"
            encrypt = true
        }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.ENCRYPT_DIRECTION), RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun encryptionWithoutKeyOrPasswordReportsNoEncPass() {
        val p = profile {
            direction = Direction.TO_SERVER
            host = "h"
            rsyncAuth = RsyncAuth.ANONYMOUS
            sources = listOf("/a")
            destination = "/b"
            encrypt = true
        }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.NO_ENC_PASS), RsyncRules.firstProblem(p, avail()))
        assertEquals(RsyncRules.Problem(RsyncRules.Error.NO_ENC_PASS), RsyncRules.firstProblem(p, avail(hasEncKey = true)))
        assertNull(RsyncRules.firstProblem(p, avail(hasEncKey = true, hasEncPassword = true)))
    }

    @Test
    fun sshWithoutUserReportsNoSshUser() {
        val p = profile {
            direction = Direction.TO_SERVER
            host = "h"
            protocol = Protocol.SSH
            sources = listOf("/a")
            destination = "/b"
        }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.NO_SSH_USER), RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun sshPasswordAuthWithoutSecretReportsNoSshPass() {
        val p = profile {
            direction = Direction.TO_SERVER
            host = "h"
            protocol = Protocol.SSH
            rsyncSshUser = "u"
            rsyncSshAuth = SshAuth.PASSWORD
            sources = listOf("/a")
            destination = "/b"
        }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.NO_SSH_PASS), RsyncRules.firstProblem(p, avail()))
        assertNull(RsyncRules.firstProblem(p, avail(hasSshPassword = true)))
    }

    @Test
    fun sshKeyAuthWithoutKeyIdReportsNoKey() {
        val p = profile {
            direction = Direction.TO_SERVER
            host = "h"
            protocol = Protocol.SSH
            rsyncSshUser = "u"
            rsyncSshKeyId = ""
            sources = listOf("/a")
            destination = "/b"
        }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.NO_KEY), RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun sshKeyIdWithoutKeyFileReportsKeyMissing() {
        val p = profile {
            direction = Direction.TO_SERVER
            host = "h"
            protocol = Protocol.SSH
            rsyncSshUser = "u"
            rsyncSshKeyId = "k1"
            sources = listOf("/a")
            destination = "/b"
        }
        assertEquals(RsyncRules.Problem(RsyncRules.Error.KEY_MISSING), RsyncRules.firstProblem(p, avail()))
    }

    @Test
    fun sshDestinationOutsideRootReportsPathOutsideWithArg() {
        val p = profile {
            direction = Direction.TO_SERVER
            host = "h"
            protocol = Protocol.SSH
            rsyncSshUser = "u"
            rsyncSshKeyId = "k1"
            rsyncSshRoot = "/home/user"
            sources = listOf("/a")
            destination = "/etc/passwd"
        }
        assertEquals(
            RsyncRules.Problem(RsyncRules.Error.PATH_OUTSIDE, "/etc/passwd"),
            RsyncRules.firstProblem(p, avail(hasSshKey = true))
        )
    }

    @Test
    fun sshSourceOutsideRootReportsPathOutside() {
        val p = profile {
            direction = Direction.FROM_SERVER
            host = "h"
            protocol = Protocol.SSH
            rsyncSshUser = "u"
            rsyncSshKeyId = "k1"
            rsyncSshRoot = "/home/user"
            sources = listOf("/etc/shadow")
            destination = "/b"
        }
        assertEquals(
            RsyncRules.Problem(RsyncRules.Error.PATH_OUTSIDE, "/etc/shadow"),
            RsyncRules.firstProblem(p, avail(hasSshKey = true))
        )
    }

    @Test
    fun readySshProfileHasNoProblem() {
        val p = profile {
            direction = Direction.TO_SERVER
            host = "h"
            protocol = Protocol.SSH
            rsyncSshUser = "u"
            rsyncSshKeyId = "k1"
            rsyncSshRoot = "/home/user"
            sources = listOf("/a")
            destination = "/home/user/backup"
        }
        assertNull(RsyncRules.firstProblem(p, avail(hasSshKey = true)))
    }
}
