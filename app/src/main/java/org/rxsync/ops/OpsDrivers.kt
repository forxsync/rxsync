package org.rxsync.ops

import android.content.Context
import org.rxsync.data.Access
import org.rxsync.data.Profile
import org.rxsync.data.Secrets
import org.rxsync.ui.FtpPromptUi
import org.rxsync.ui.HostKeyPromptUi

/** Драйвер файловых операций для стороны профиля: устройство, SFTP или FTP/FTPS. Новый протокол
 * подключается здесь своим драйвером [FileOps]. */
object OpsDrivers {

    fun open(ctx: Context, profile: Profile, local: Boolean): FileOps {
        if (local) return LocalOps()
        if (profile.access == Access.SFTP) return SftpOps(ctx, profile, HostKeyPromptUi.create())
        if (profile.access == Access.SMB) {
            val id = profile.id
            return SmbOps(profile.host, profile.smbPort, profile.ftpUser, profile.smbDomain, { Secrets.smbPassword(ctx, id) })
        }
        val secure = profile.ftpSecure
        val port = if (secure) profile.ftpsPort else profile.ftpPort
        val id = profile.id
        return FtpOps(
            profile.host, port, profile.ftpUser, secure, profile.ftpFingerprint,
            FtpPromptUi.create(), { Secrets.ftpPassword(ctx, id) }, profile.ftpCompatTls
        )
    }
}
