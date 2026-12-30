package org.rxsync.ui

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.rxsync.data.Profile
import org.rxsync.net.FtpLs
import org.rxsync.net.SftpLs
import org.rxsync.ops.OpsSummary
import org.rxsync.util.appScope
import java.io.File

/**
 * Экран, который открывает окно обзора папок: получает выбранную папку, просьбу
 * переключить сторону профиля, закрытие окна и подтверждённый отпечаток FTPS.
 *
 * Номер окна ([onBrowserPick] и другие — первый аргумент) задаёт вызывающий экран:
 * по нему после поворота экрана окно снова находит, кому отдать ответ.
 */
interface BrowserHost {
    fun onBrowserPick(id: String, path: String)
    fun onBrowserSwitch(id: String, path: String)
    fun onBrowserClosed(id: String)
    fun onBrowserFingerprint(id: String, fingerprint: String)
}

/**
 * Состояние окна обзора папок, которое живёт дольше экрана: где сейчас открыта папка,
 * её содержимое, строка состояния и открытые соединения FTP/SFTP.
 *
 * Нужно, чтобы поворот экрана не закрывал окно и не терял открытую папку и соединение.
 */
class BrowserWindow(
    val id: String,
    val profile: Profile,
    val local: Boolean,
    val title: String,
    val switchLabel: String?,
    val otherPath: String?,
    val otherMissingMessage: String,
    val serverRoot: String,
    val startPath: String
) {
    /** Что показано в строке пути. */
    var pathText: String = ""

    /** Текст строки состояния: загрузка, число папок и файлов или ошибка. */
    var statusText: String = ""
    var busy: Boolean = false

    /** В строке состояния показано число папок и файлов (по ней узнаём, что список загружен). */
    var countShown: Boolean = false

    /** Первый список уже запрошен (повторно после поворота не запрашиваем). */
    var started: Boolean = false
    var loaded: Boolean = false
    var currentDir: File? = null
    var hasParent: Boolean = false
    val dirs = ArrayList<String>()
    val files = ArrayList<Pair<String, Long>>()
    var seq: Int = 0

    /** Сообщение об ошибке, которое ещё не показано всплывающей строкой. */
    var pendingToast: String? = null

    // ---------- отметки объектов и файловые операции ----------

    /** Режим отметок: после долгого нажатия у папок и файлов квадратики с галками. */
    var picking: Boolean = false

    /** Отмеченные объекты — имена в открытой сейчас папке. */
    val picked = HashSet<String>()

    /** Пункты открытого меню действий: какое действие за каким номером пункта. */
    var opsMenu: List<String> = emptyList()

    /** Итог задания, который ещё не показан. */
    var opsResult: OpsSummary? = null

    /** Перечитать открытую папку при следующей перерисовке (после операций). */
    var reload: Boolean = false

    // FTP/FTPS: одно соединение на всё время окна — переход по папкам не открывает
    // новое соединение и не повторяет TLS-рукопожатие.
    var ftpSession: FtpLs.Session? = null

    // SFTP: одно SSH-соединение и один SFTP-канал на всё время окна.
    var sftpSession: SftpLs.Session? = null

    /** Корутинная область окна: обзор и создание папок отменяются вместе с закрытием окна. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Показанное сейчас окно: перерисовать по новому состоянию. */
    var onUi: (() -> Unit)? = null

    /** Закрывает соединения в фоне и отменяет начатые запросы. */
    fun close() {
        scope.cancel()
        // Соединение FTP/FTPS закрываем в фоне (прощание QUIT и закрытие сокета).
        val s = ftpSession
        ftpSession = null
        if (s != null) appScope.launch { s.close() }
        // SFTP-канал и SSH-соединение — так же в фоне.
        val ss = sftpSession
        sftpSession = null
        if (ss != null) appScope.launch { ss.close() }
    }
}

/** Окна обзора папок экрана: переживают пересоздание окна (поворот, смена темы). */
class BrowserWindows : ViewModel() {
    val windows = HashMap<String, BrowserWindow>()

    override fun onCleared() {
        for (w in windows.values) w.close()
        windows.clear()
    }
}
