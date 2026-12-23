package org.rxsync.ui

import android.app.Activity
import org.rxsync.net.FtpClient
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Диалог подтверждения сертификата нового FTPS-сервера (первое подключение к host:порт). */
object FtpPromptUi {

    fun create(activity: Activity): FtpClient.FingerprintPrompt = object : FtpClient.FingerprintPrompt {
        override fun confirmNew(host: String, port: Int, fingerprint: String): Boolean {
            if (activity.isFinishing || activity.isDestroyed) return false
            val latch = CountDownLatch(1)
            var accepted = false
            activity.runOnUiThread {
                try {
                    ThemedDialog.Builder(activity)
                        .setTitle("Новый сервер FTPS")
                        .setMessage(
                            "Сервер $host:$port предъявил сертификат.\n\n" +
                                "Отпечаток SHA-256:\n$fingerprint\n\n" +
                                "Доверять этому серверу и запомнить сертификат? При следующих " +
                                "подключениях он будет сверяться с сохранённым отпечатком."
                        )
                        .setPositiveButton("Доверять") { _, _ ->
                            accepted = true
                            latch.countDown()
                        }
                        .setNegativeButton("Отмена") { _, _ -> latch.countDown() }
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
