package org.rxsync.ui

import android.os.Handler
import android.os.Looper
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import org.rxsync.app.R
import org.rxsync.ops.OpsChoice
import org.rxsync.ops.OpsPath
import org.rxsync.ops.OpsProgress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Окна файловых операций: ход задания ([OpsRunDialog]) и вопрос о существующем объекте
 * назначения ([OpsAskDialog]). Состояние хранится здесь, поэтому поворот экрана окна
 * не теряет.
 */
object OpsDialogs {

    private val main = Handler(Looper.getMainLooper())

    /** Экран на переднем плане: в нём показываются окна. Ссылка снимается в onPause. */
    @Volatile
    private var foreground: FragmentActivity? = null

    // ---------- ход задания ----------

    /** Идёт задание: второе одновременно не запускается. */
    @Volatile
    var running: Boolean = false
        private set

    /** Попросили остановить (кнопка «Остановить»). */
    @Volatile
    var stopping: Boolean = false
        private set

    /** Остановка запрошена — задание останавливается между файлами. */
    val cancelled: Boolean get() = stopping

    /** Название задания (строка ресурса). */
    @Volatile
    var titleRes: Int = 0
        private set

    /** Последняя строка хода. */
    @Volatile
    var progress: OpsProgress? = null
        private set

    /** Показанное окно хода: перерисовать по новому состоянию. */
    @Volatile
    var listener: (() -> Unit)? = null

    fun start(title: Int) {
        running = true
        stopping = false
        titleRes = title
        progress = null
        main.post { showProgress() }
    }

    fun progress(p: OpsProgress) {
        progress = p
        main.post { listener?.invoke() }
    }

    fun stop() {
        if (!running) return
        stopping = true
        main.post { listener?.invoke() }
    }

    fun finish() {
        running = false
        stopping = false
        main.post { hideProgress() }
    }

    private fun showProgress() {
        val act = foreground ?: return
        if (!running || act.isFinishing || act.isDestroyed) return
        val fm = act.supportFragmentManager
        if (fm.isDestroyed || fm.findFragmentByTag(TAG_RUN) != null) return
        try {
            OpsRunDialog().show(fm, TAG_RUN)
        } catch (ignored: Exception) {
            // Экран занят сохранением состояния — окно хода не обязательное, задание идёт.
        }
    }

    private fun hideProgress() {
        val act = foreground ?: return
        val f = act.supportFragmentManager.findFragmentByTag(TAG_RUN) as? DialogFragment ?: return
        f.dismissAllowingStateLoss()
    }

    // ---------- вопрос об объекте назначения ----------

    /** Ожидающий вопрос: варианты ответа и защёлка. */
    class Ask(val title: String, val message: String, val options: List<String>, val choices: List<OpsChoice>) {
        val latch = CountDownLatch(1)

        @Volatile
        var result: Int = -1
            private set

        @Volatile
        private var done = false

        /** Ответ (номер пункта; −1 — окно закрыли). Засчитывается один раз. */
        @Synchronized
        fun resolve(index: Int) {
            if (done) return
            done = true
            result = index
            latch.countDown()
        }
    }

    /** Вопрос, который сейчас ждёт ответа (одно задание — один вопрос за раз). */
    @Volatile
    var pending: Ask? = null
        private set

    fun resolveAsk(index: Int) {
        pending?.resolve(index)
    }

    /**
     * Спрашивает, что делать с существующим объектом назначения [dest]. Слияние
     * предлагается, когда копируется папка и в назначении тоже папка и слияние разрешено
     * ([allowMerge]; при переименовании оно не предлагается). Вызывается из рабочего
     * потока; окно закрыли — объект пропускается.
     */
    fun chooseConflict(
        dest: String,
        sourceDir: Boolean,
        destDir: Boolean,
        allowMerge: Boolean = true
    ): OpsChoice {
        val options = ArrayList<String>()
        val choices = ArrayList<OpsChoice>()
        options.add(Str.get(R.string.ops_replace)); choices.add(OpsChoice.REPLACE)
        options.add(Str.get(R.string.ops_replace_all)); choices.add(OpsChoice.REPLACE_ALL)
        if (sourceDir && destDir && allowMerge) {
            options.add(Str.get(R.string.ops_merge)); choices.add(OpsChoice.MERGE)
            options.add(Str.get(R.string.ops_merge_all)); choices.add(OpsChoice.MERGE_ALL)
        }
        options.add(Str.get(R.string.ops_skip)); choices.add(OpsChoice.SKIP)
        options.add(Str.get(R.string.ops_skip_all)); choices.add(OpsChoice.SKIP_ALL)
        val ask = Ask(
            Str.get(R.string.ops_conflict_title),
            Str.get(R.string.ops_conflict_msg, OpsPath.name(dest)),
            options, choices
        )
        pending = ask
        if (foreground == null) {
            // Спросить некого (приложение в фоне или экран закрывается): не ждём
            // таймаутом — задание останавливается, объект пропускается.
            pending = null
            stop()
            return OpsChoice.SKIP
        }
        main.post { showAsk() }
        val ok = try {
            ask.latch.await(ASK_MINUTES, TimeUnit.MINUTES) && ask.result >= 0
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        pending = null
        main.post { hideAsk() }
        return if (ok) choices[ask.result] else OpsChoice.SKIP
    }

    private fun showAsk() {
        val act = foreground ?: return
        if (pending == null || act.isFinishing || act.isDestroyed) return
        val fm = act.supportFragmentManager
        if (fm.isDestroyed || fm.findFragmentByTag(TAG_ASK) != null) return
        try {
            OpsAskDialog().show(fm, TAG_ASK)
        } catch (ignored: Exception) {
        }
    }

    private fun hideAsk() {
        val act = foreground ?: return
        val f = act.supportFragmentManager.findFragmentByTag(TAG_ASK) as? DialogFragment ?: return
        f.dismissAllowingStateLoss()
    }

    // ---------- передний экран ----------

    /**
     * Экран вышел на передний план: показать ожидающие окна в нём, а окна, которых быть
     * не должно (задание завершилось, пока приложение было в фоне; вопрос уже снят), —
     * убрать.
     */
    fun onResumed(activity: FragmentActivity) {
        foreground = activity
        if (running) main.post { showProgress() } else main.post { hideProgress() }
        if (pending != null) main.post { showAsk() } else main.post { hideAsk() }
    }

    /**
     * Экран ушёл с переднего плана: в нём окно больше не показываем. При повороте экран
     * скоро вернётся в новом виде — передний план не снимается, вопрос о конфликте
     * не считается «без экрана».
     */
    fun onPaused(activity: FragmentActivity) {
        if (activity.isChangingConfigurations) return
        if (foreground === activity) foreground = null
    }

    private const val TAG_RUN = "rx_ops_run"
    private const val TAG_ASK = "rx_ops_ask"
    private const val ASK_MINUTES = 10L
}
