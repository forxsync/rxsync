package org.rxsync.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import org.rxsync.app.R
import org.rxsync.net.Ssh
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Диалог подтверждения ключа нового SSH-сервера (первое подключение к host:port).
 *
 * Вызывается из сетевого потока и ждёт ответа, поэтому здесь не корутина: диалог
 * показывается в главном потоке, а вызывающий поток ждёт на защёлке.
 */
object HostKeyPromptUi {

    fun create(activity: Activity): Ssh.HostKeyPrompt = object : Ssh.HostKeyPrompt {
        override fun confirmNew(host: String, port: Int, keyType: String, fingerprint: String): Boolean {
            if (activity.isFinishing || activity.isDestroyed) return false
            val latch = CountDownLatch(1)
            var accepted = false
            activity.runOnUiThread {
                try {
                    ThemedDialog.Builder(activity)
                        .setTitle(R.string.ssh_new_server_title)
                        .setMessage(activity.getString(R.string.ssh_new_msg, host, port, keyType, fingerprint))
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

    /** Ищет Activity в контексте (на случай, если диалог открыт из адаптера). */
    fun findActivity(ctx: Context?): Activity? {
        var c = ctx
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }
}
