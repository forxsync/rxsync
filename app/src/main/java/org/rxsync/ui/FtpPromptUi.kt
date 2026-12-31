package org.rxsync.ui

import org.rxsync.net.FtpClient

/**
 * Окно подтверждения сертификата нового FTPS-сервера (первое подключение к host:порт).
 *
 * Вызывается из сетевого потока и ждёт ответа, поэтому здесь не корутина: окно
 * показывает [PromptDialog] в текущем экране, а вызывающий поток ждёт на защёлке.
 * Экран не запоминается: если его пересоздали поворотом, окно откроется в новом.
 */
object FtpPromptUi {

    fun create(): FtpClient.FingerprintPrompt = object : FtpClient.FingerprintPrompt {
        override fun confirmNew(host: String, port: Int, fingerprint: String): Boolean =
            PendingPrompts.ask(PendingPrompts.KIND_FTP, host, port, "", fingerprint)
    }
}
