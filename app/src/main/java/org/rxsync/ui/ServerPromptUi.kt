package org.rxsync.ui

import org.rxsync.net.FtpClient
import org.rxsync.net.Ssh

/**
 * Окна подтверждения нового сервера: сертификат FTPS и ключ SSH (первое подключение
 * к host:порт). Вызываются из сетевого потока и ждут ответа, поэтому здесь не корутина:
 * окно показывает [PromptDialog] в текущем экране, а вызывающий поток ждёт на защёлке.
 * Экран не запоминается: если его пересоздали поворотом, окно откроется в новом.
 */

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
