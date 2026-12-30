package org.rxsync.ops

import android.content.Context
import org.rxsync.data.Access
import org.rxsync.data.Profile
import org.rxsync.data.Secrets
import org.rxsync.ui.FtpPromptUi
import org.rxsync.ui.HostKeyPromptUi

/**
 * Драйвер файловых операций для стороны профиля: устройство или сервер.
 *
 * Сторона сервера выбирается по типу доступа профиля: SFTP или FTP/FTPS. Новый протокол
 * (SMB, WebDAV и другие) подключается здесь одной строкой и своим драйвером [FileOps];
 * движок операций и окно обзора о протоколе ничего не знают.
 */
object OpsDrivers {

    /** [local] — сторона устройства, иначе сторона сервера профиля. */
    fun open(ctx: Context, profile: Profile, local: Boolean): FileOps {
        if (local) return LocalOps()
        if (profile.access == Access.SFTP) return SftpOps(ctx, profile, HostKeyPromptUi.create())
        val secure = profile.ftpSecure
        val port = if (secure) profile.ftpsPort else profile.ftpPort
        val id = profile.id
        return FtpOps(
            profile.host, port, profile.ftpUser, secure, profile.ftpFingerprint,
            FtpPromptUi.create(), { Secrets.ftpPassword(ctx, id) }, profile.ftpCompatTls
        )
    }
}
