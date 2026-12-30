package org.rxsync.ui

import android.app.Activity
import android.content.pm.PackageManager
import android.widget.EditText
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import org.rxsync.app.R
import org.rxsync.data.Access
import org.rxsync.data.Direction
import org.rxsync.data.Profile
import org.rxsync.data.SshPaths
import org.rxsync.util.Storage

/**
 * Выбор папки для профиля: обзор локальных папок и папок на FTP/FTPS/SFTP, а также
 * запрос доступа к общей памяти, если его ещё нет.
 *
 * Экран сообщает текущий профиль, выбранное направление и поля «Источник» и «Назначение»
 * (выбранный путь пишется в них), а получает подтверждённый в обзоре отпечаток
 * сертификата через [onFingerprint] и признак закрытия обзора через [onClosed].
 */
class ProfileBrowser(
    private val activity: Activity,
    private val profile: () -> Profile,
    /** Значение выбранного направления ([Direction.…]). */
    private val direction: () -> String,
    private val source: EditText,
    private val destination: EditText,
    /** Перед открытием обзора экран сохраняет введённое в профиль. */
    private val beforeOpen: () -> Unit,
    private val onFingerprint: (String) -> Unit,
    private val onClosed: () -> Unit
) {

    /** Какую папку пользователь хотел открыть, когда запрашивалось разрешение на память. */
    private var pendingSource: Boolean? = null

    /** Кнопка-папка: диалог выбора локальной папки или папки на FTP/FTPS. */
    fun open(isSource: Boolean) {
        beforeOpen()
        val local = sideLocal(isSource)
        if (local && !hasStorage()) {
            pendingSource = isSource
            requestStorage()
            return
        }
        val remoteDefault = if (profile().access == Access.SFTP) "" else "/"
        val start = if (isSource) {
            source.firstOrNullLine() ?: (if (local) localStart() else remoteDefault)
        } else {
            destination.text.toString().trim().ifEmpty { if (local) localStart() else remoteDefault }
        }
        show(isSource, start)
    }

    /** Возврат на экран: доступ к памяти появился — открываем отложенный обзор. */
    fun resume() {
        val want = pendingSource ?: return
        if (!hasStorage()) return
        pendingSource = null
        open(want)
    }

    /** Результат запроса разрешения на память (Android 10 и ниже). */
    fun onRequestPermissionsResult(requestCode: Int, grantResults: IntArray) {
        if (requestCode != REQ_STORAGE) return
        val want = pendingSource
        pendingSource = null
        if (want == null) return
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            open(want)
        } else {
            Toast.makeText(activity, activity.getString(R.string.edit_need_storage), Toast.LENGTH_LONG).show()
        }
    }

    private fun show(isSource: Boolean, start: String) {
        val local = sideLocal(isSource)
        val localMode = direction() == Direction.LOCAL
        val otherLocal = sideLocal(!isSource)
        val switchLabel = when {
            localMode -> activity.getString(if (isSource) R.string.item_dest else R.string.item_source)
            otherLocal -> activity.getString(R.string.main_switch_device)
            else -> activity.getString(R.string.main_switch_server)
        }
        val otherPath = if (isSource) {
            destination.text.toString().trim().ifEmpty { null }
        } else {
            source.firstOrNullLine()
        }
        val missing = activity.getString(if (isSource) R.string.main_dest_first else R.string.main_source_first)
        val prof = profile()
        val title = when {
            local || localMode -> activity.getString(R.string.main_pick_title)
            prof.access == Access.RSYNC -> activity.getString(R.string.main_pick_rsync)
            prof.access == Access.SFTP -> activity.getString(R.string.main_pick_sftp)
            prof.ftpSecure -> activity.getString(R.string.main_pick_ftps)
            else -> activity.getString(R.string.main_pick_ftp)
        }
        BrowserDialog.show(
            activity = activity,
            id = idOf(isSource),
            profile = prof,
            local = local,
            title = title,
            startPath = start,
            switchLabel = switchLabel,
            otherPath = otherPath,
            otherMissingMessage = missing,
            serverRoot = SshPaths.normalize(prof.sshRoot)
        )
    }

    /** Номер окна обзора: сторона профиля (источник или назначение). */
    private fun idOf(isSource: Boolean): String = if (isSource) ID_SOURCE else ID_DEST

    /** Ответ окна обзора: выбрана папка. */
    fun onPick(id: String, path: String) {
        applyPick(id == ID_SOURCE, path)
    }

    /** Ответ окна обзора: переключение на другую сторону профиля. */
    fun onSwitch(id: String, path: String) {
        show(id == ID_SOURCE, path)
    }

    /** Окно обзора закрыто без выбора: экран перечитывает доверие к ключу и сертификату. */
    fun onClosed(id: String) {
        onClosed()
    }

    /** В обзоре подтверждён отпечаток сертификата FTPS. */
    fun onFingerprint(id: String, fp: String) {
        onFingerprint(fp)
    }

    /** Выбранный путь: в источник — новой строкой (без повторов), в назначение — заменой. */
    private fun applyPick(isSource: Boolean, path: String) {
        if (isSource) {
            val lines = source.text.toString().lines().map { it.trim() }
                .filter { it.isNotEmpty() }.toMutableList()
            if (!lines.contains(path)) lines.add(path)
            source.setText(lines.joinToString("\n"))
        } else {
            destination.setText(path)
        }
    }

    /** Куда ведёт путь для этой стороны: на устройство или на сервер. */
    private fun sideLocal(isSource: Boolean): Boolean = when (direction()) {
        Direction.LOCAL -> true
        Direction.FROM_SERVER -> !isSource
        else -> isSource
    }

    private fun localStart(): String = Storage.startDir(activity)

    private fun hasStorage(): Boolean = Storage.hasAccess(activity)

    /**
     * Запрос доступа к папкам в общей памяти: на Android 11 и новее — системный экран
     * «Доступ ко всем файлам», на Android 10 и ниже — обычный запрос разрешения на память.
     */
    private fun requestStorage() {
        if (Storage.needsAllFiles()) {
            val act = activity as? FragmentActivity
            if (act == null) {
                onStorageCancelled()
            } else {
                StoragePrompt.show(act, ID_STORAGE)
            }
        } else {
            Storage.requestLegacy(activity, REQ_STORAGE)
        }
    }

    /** Отказ от перехода в системные настройки: отложенный обзор сбрасывается. */
    fun onStorageCancelled() {
        pendingSource = null
        Toast.makeText(activity, activity.getString(R.string.edit_need_storage), Toast.LENGTH_LONG).show()
    }

    private fun EditText.firstOrNullLine(): String? =
        text.toString().lines().map { it.trim() }.firstOrNull { it.isNotEmpty() }

    companion object {
        private const val REQ_STORAGE = 2
        const val ID_SOURCE = "edit:s"
        const val ID_DEST = "edit:d"

        /** Окно перехода в системные настройки «Доступ ко всем файлам». */
        const val ID_STORAGE = "edit:storage"
    }
}
