package org.rxsync.ui

import android.app.Activity
import org.rxsync.app.R
import org.rxsync.net.FtpClient
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Диалог подтверждения сертификата нового FTPS-сервера (первое подключение к host:порт).
 *
 * Вызывается из сетевого потока и ждёт ответа, поэтому здесь не корутина: диалог
 * показывается в главном потоке, а вызывающий поток ждёт на защёлке.
 */
object FtpPromptUi {

    fun create(activity: Activity): FtpClient.FingerprintPrompt = object : FtpClient.FingerprintPrompt {
        override fun confirmNew(host: String, port: Int, fingerprint: String): Boolean {
            if (activity.isFinishing || activity.isDestroyed) return false
            val latch = CountDownLatch(1)
            var accepted = false
            activity.runOnUiThread {
                try {
                    ThemedDialog.Builder(activity)
                        .setTitle(R.string.ftp_new_title)
                        .setMessage(activity.getString(R.string.ftp_new_msg, host, port, fingerprint))
                        .setPositiveButton(R.string.prompt_trust) { _, _ ->
                            accepted = true
                            latch.countDown()
                        }
                        .setNegativeButton(R.string.common_cancel) { _, _ -> latch.countDown() }
                        .setOnCancelListener { latch.countDown() }
                        // Диалог закрылся без ответа (экран выключили, активность ушла) —
                        // не держим подключение до таймаута: отказ безопасен.
                        .setOnDismissListener { latch.countDown() }
                        .show()
                } catch (e: Exception) {
                    latch.countDown()
                }
            }
            try {
                latch.await(5, TimeUnit.MINUTES)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            return accepted
        }
    }
}
