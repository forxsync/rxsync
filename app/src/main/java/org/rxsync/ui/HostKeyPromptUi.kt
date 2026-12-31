package org.rxsync.ui

import org.rxsync.net.Ssh

/**
 * Окно подтверждения ключа нового SSH-сервера (первое подключение к host:port).
 *
 * Вызывается из сетевого потока и ждёт ответа, поэтому здесь не корутина: окно
 * показывает [PromptDialog] в текущем экране, а вызывающий поток ждёт на защёлке.
 * Экран не запоминается: если его пересоздали поворотом, окно откроется в новом.
 */
object HostKeyPromptUi {

    fun create(): Ssh.HostKeyPrompt = object : Ssh.HostKeyPrompt {
        override fun confirmNew(host: String, port: Int, keyType: String, fingerprint: String): Boolean =
            PendingPrompts.ask(PendingPrompts.KIND_SSH, host, port, keyType, fingerprint)
    }
}
