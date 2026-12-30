package org.rxsync.ui

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import org.rxsync.app.R
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Ожидающие ответа запросы подтверждения: ключ нового SSH-сервера и сертификат FTPS.
 *
 * Подключение идёт в фоновом потоке и ждёт ответа на защёлке, а само окно показывает
 * [PromptDialog] в текущем экране. Запрос хранится здесь, а не в окне, поэтому поворот
 * экрана окно не теряет: новый экземпляр окна берёт тот же запрос по его номеру.
 */
object PendingPrompts {

    const val KIND_SSH = 0
    const val KIND_FTP = 1

    /** Один запрос: данные для окна, защёлка и ответ. */
    class Request(
        val id: String,
        val kind: Int,
        val host: String,
        val port: Int,
        val keyType: String,
        val fingerprint: String
    ) {
        val latch = CountDownLatch(1)

        @Volatile
        var result: Boolean = false

        @Volatile
        var resolved: Boolean = false

        /** Окно уже показано: запрос убирается только вместе с окном. */
        @Volatile
        var shown: Boolean = false
    }

    private val requests = ConcurrentHashMap<String, Request>()
    private val seq = AtomicLong()
    private val main = Handler(Looper.getMainLooper())

    /** Экран на переднем плане: в нём показывается окно. Ссылка снимается в onPause. */
    @Volatile
    private var foreground: FragmentActivity? = null

    /** Ждёт ответа из фонового потока; при отказе или по таймауту возвращает false. */
    fun ask(kind: Int, host: String, port: Int, keyType: String, fingerprint: String): Boolean {
        val req = Request(seq.incrementAndGet().toString(), kind, host, port, keyType, fingerprint)
        requests[req.id] = req
        val tag = tagOf(req.id)
        main.post { showNow(req.id, tag) }
        val ok = try {
            req.latch.await(5, TimeUnit.MINUTES)
            req.result
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        // Окно так и не показали (переднего экрана не было) — запрос больше не нужен.
        if (!req.shown && !req.resolved) requests.remove(req.id)
        return ok
    }

    fun find(id: String): Request? = requests[id]

    fun forget(id: String) {
        requests.remove(id)
    }

    /** Записывает ответ (один раз) и отпускает ожидающий поток. */
    fun resolve(id: String, accepted: Boolean) {
        val req = requests[id] ?: return
        if (req.resolved) return
        req.result = accepted
        req.resolved = true
        req.latch.countDown()
    }

    /** Экран вышел на передний план: показываем ожидающие запросы. */
    fun onResumed(activity: FragmentActivity) {
        foreground = activity
        for (id in requests.keys) {
            val tag = tagOf(id)
            main.post { showNow(id, tag) }
        }
    }

    /** Экран ушёл с переднего плана: в нём окно больше не показываем. */
    fun onPaused(activity: FragmentActivity) {
        if (foreground === activity) foreground = null
    }

    private fun tagOf(id: String): String = "rx_prompt_$id"

    private fun showNow(id: String, tag: String) {
        val act = foreground ?: return
        if (act.isFinishing || act.isDestroyed) return
        val req = requests[id] ?: return
        if (req.resolved) return
        val fm = act.supportFragmentManager
        if (fm.isDestroyed || fm.findFragmentByTag(tag) != null) return
        try {
            fm.beginTransaction().add(PromptDialog.newInstance(id), tag).commitNowAllowingStateLoss()
        } catch (ignored: Exception) {
            // Экран не готов принять окно — покажем при следующем выходе на передний план.
        }
    }
}

/**
 * Окно подтверждения ключа SSH-сервера или сертификата FTPS.
 *
 * Живёт в окне экрана (Fragment), поэтому переживает поворот: при пересоздании
 * экрана окно создаётся заново с тем же номером запроса из [PendingPrompts].
 */
class PromptDialog : DialogFragment() {

    /**
     * Вид окна уже уничтожен (поворот, уход экрана). Закрытие при этом приходит
     * отложенным сообщением уже после onDestroyView, поэтому признак не снимается:
     * иначе поворот засчитывался бы как отказ.
     */
    private var viewGone = false

    private val requestId: String
        get() = arguments?.getString(ARG_ID) ?: ""

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val req = PendingPrompts.find(requestId) ?: return Dialog(requireContext())
        req.shown = true
        val ctx = requireContext()
        val title: Int
        val message: String
        if (req.kind == PendingPrompts.KIND_FTP) {
            title = R.string.ftp_new_title
            message = ctx.getString(R.string.ftp_new_msg, req.host, req.port, req.fingerprint)
        } else {
            title = R.string.ssh_new_server_title
            message = ctx.getString(R.string.ssh_new_msg, req.host, req.port, req.keyType, req.fingerprint)
        }
        return ThemedDialog.Builder(ctx)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(R.string.prompt_trust) { _, _ -> PendingPrompts.resolve(requestId, true) }
            .setNegativeButton(R.string.common_cancel) { _, _ -> PendingPrompts.resolve(requestId, false) }
            .create()
    }

    override fun onStart() {
        // Запрос уже завершён (таймаут или этот же экран показал окно заново) — окно не нужно.
        if (PendingPrompts.find(requestId) == null) {
            dismissAllowingStateLoss()
            return
        }
        super.onStart()
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        PendingPrompts.resolve(requestId, false)
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        if (!viewGone) PendingPrompts.resolve(requestId, false)
    }

    override fun onDestroyView() {
        viewGone = true
        super.onDestroyView()
    }

    override fun onDestroy() {
        val act = activity
        val keep = act != null && act.isChangingConfigurations && !act.isFinishing
        if (!keep) {
            // Экран закрыли — ожидающее подключение не держим: отказ безопасен.
            PendingPrompts.resolve(requestId, false)
            PendingPrompts.forget(requestId)
        }
        super.onDestroy()
    }

    companion object {
        private const val ARG_ID = "id"

        fun newInstance(id: String): PromptDialog = PromptDialog().apply {
            arguments = Bundle().apply { putString(ARG_ID, id) }
        }
    }
}
