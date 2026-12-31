package org.rxsync.ui

import org.rxsync.net.FtpClient
import org.rxsync.net.Ssh

/** Окна подтверждения нового сервера: сертификат FTPS и ключ SSH; поток ждёт ответа. */

/** Сертификат нового FTPS-сервера. */
object FtpPromptUi {

    fun create(): FtpClient.FingerprintPrompt = object : FtpClient.FingerprintPrompt {
        override fun confirmNew(host: String, port: Int, fingerprint: String): Boolean =
            PendingPrompts.ask(PendingPrompts.KIND_FTP, host, port, "", fingerprint)
    }
}

/** Ключ нового SSH-сервера. */
object HostKeyPromptUi {

    fun create(): Ssh.HostKeyPrompt = object : Ssh.HostKeyPrompt {
        override fun confirmNew(host: String, port: Int, keyType: String, fingerprint: String): Boolean =
            PendingPrompts.ask(PendingPrompts.KIND_SSH, host, port, keyType, fingerprint)
    }
}
