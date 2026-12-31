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
import org.rxsync.net.SmbFs
import org.rxsync.ops.OpsSummary
import org.rxsync.util.appScope
import java.io.File

/** Экран, открывающий окно обзора папок: получает выбранную папку, переключение стороны, закрытие
 * окна и отпечаток FTPS. */
interface BrowserHost {
    fun onBrowserPick(id: String, path: String)
    fun onBrowserSwitch(id: String, path: String)
    fun onBrowserClosed(id: String)
    fun onBrowserFingerprint(id: String, fingerprint: String)
}

/** Состояние окна обзора папок, которое живёт дольше экрана: где сейчас открыта папка, её
 * содержимое, строка состояния и открытые соединения FTP/SFTP. */
class BrowserWindow(
    val id: String,
    val profile: Profile,
    val local: Boolean,
    val title: String,
    val switchLabel: String?,
    val otherPath: String?,
    val otherMissingMessage: String,
    val serverRoot: String,
    val startPath: String,
    /** Открытие папки `*-Encrypted` показывает окно просмотра архива (а не список папки). */
    val archiveView: Boolean = false
) {
    var pathText: String = ""

    var statusText: String = ""
    var busy: Boolean = false

    var countShown: Boolean = false

    var started: Boolean = false
    var loaded: Boolean = false
    var currentDir: File? = null
    var hasParent: Boolean = false
    val dirs = ArrayList<String>()
    val files = ArrayList<Pair<String, Long>>()
    var seq: Int = 0

    var pendingToast: String? = null

    var picking: Boolean = false

    val picked = HashSet<String>()

    var opsMenu: List<String> = emptyList()

    var opsResult: OpsSummary? = null

    /** Вид последнего задания файловых операций ([BrowserOpsRun.KIND_...]) — для итога. */
    var opsKind: Int = -1

    /** Объекты, которые не удалось перенести в корзину: окно с предложением удалить их навсегда. */
    var trashFail: List<org.rxsync.ops.OpsItem>? = null

    /** Причина первого сбоя переноса в корзину (показывается в окне под сообщением). */
    var trashReason: String = ""

    /** Размер корзины для предупреждения о 1 ГБ (0 — предупреждать не надо). */
    var trashWarn: Long = 0L

    /** Объекты, не перенесённые в корзину: их можно удалить навсегда. */
    var opsFailed: List<org.rxsync.ops.OpsItem>? = null

    var reload: Boolean = false

    // FTP/FTPS: одно соединение на всё время окна — переход по папкам не открывает
    // новое соединение и не повторяет TLS-рукопожатие.
    var ftpSession: FtpLs.Session? = null

    // SFTP: одно SSH-соединение и один SFTP-канал на всё время окна.
    var sftpSession: SftpLs.Session? = null

    // SMB: одно соединение и один сеанс на всё время окна.
    var smbSession: SmbFs? = null

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var onUi: (() -> Unit)? = null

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
        // SMB-соединение — так же в фоне.
        val ms = smbSession
        smbSession = null
        if (ms != null) appScope.launch { ms.close() }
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
