package org.rxsync.ui

import org.rxsync.data.Access
import org.rxsync.data.Direction

/**
 * Чистые правила главного экрана: меню, правка порядка карточек, обзор папок
 * с карточки, отложенные действия после запроса доступа к памяти. Без Android —
 * проверяются юнит-тестом на JVM.
 */
object MainRules {

    /** Пункты главного меню (⋮). «Изменить порядок карточек» — только если профилей больше одного. */
    enum class Menu { REORDER, SETTINGS, ABOUT }

    fun mainMenu(count: Int): List<Menu> {
        val list = ArrayList<Menu>()
        if (count > 1) list.add(Menu.REORDER)
        list.add(Menu.SETTINGS)
        list.add(Menu.ABOUT)
        return list
    }

    /** Пункты меню профиля (долгое нажатие). */
    enum class Item { CLONE, RESTORE, ACTIVATE, DEACTIVATE, DELETE, LOG }

    fun profileMenu(cloneAllowed: Boolean, hasRestore: Boolean, active: Boolean): List<Item> {
        val list = ArrayList<Item>()
        if (cloneAllowed) list.add(Item.CLONE)
        if (hasRestore) list.add(Item.RESTORE)
        list.add(if (active) Item.DEACTIVATE else Item.ACTIVATE)
        list.add(Item.DELETE)
        list.add(Item.LOG)
        return list
    }

    /** Можно ли войти в правку порядка карточек. */
    enum class EditCheck { WAIT, NEED_TWO, OK }

    /** Идёт батч или синхронизация — ждать; профилей меньше двух — нечего менять; иначе можно. */
    fun editCheck(batchActive: Boolean, running: Int, count: Int): EditCheck = when {
        batchActive || running > 0 -> EditCheck.WAIT
        count < 2 -> EditCheck.NEED_TWO
        else -> EditCheck.OK
    }

    /**
     * С какой папки начать обзор: явный [startOverride], иначе первый непустой источник
     * (для источника) или назначение (для назначения), иначе папка по умолчанию —
     * стартовая папка устройства ([localStart]) или корень сервера (для SFTP — пусто).
     */
    fun folderStart(
        local: Boolean,
        isSource: Boolean,
        access: String,
        sources: List<String>,
        destination: String,
        localStart: String,
        startOverride: String?
    ): String {
        if (startOverride != null) return startOverride
        val remoteDefault = if (access == Access.SFTP) "" else "/"
        return if (isSource) {
            sources.firstOrNull { it.isNotBlank() } ?: (if (local) localStart else remoteDefault)
        } else {
            destination.ifBlank { if (local) localStart else remoteDefault }
        }
    }

    /** Заголовок окна обзора папок: с устройства или по протоколу доступа. */
    enum class PickTitle { DEVICE, RSYNC, SFTP, FTPS, FTP }

    fun pickTitle(local: Boolean, direction: String, access: String, ftpSecure: Boolean): PickTitle = when {
        local || direction == Direction.LOCAL -> PickTitle.DEVICE
        access == Access.RSYNC -> PickTitle.RSYNC
        access == Access.SFTP -> PickTitle.SFTP
        ftpSecure -> PickTitle.FTPS
        else -> PickTitle.FTP
    }

    /** Кнопка смены стороны в окне обзора: другой пункт профиля, устройство или сервер. */
    enum class SwitchKind { OTHER_ITEM, DEVICE, SERVER }

    fun switchKind(direction: String, otherLocal: Boolean): SwitchKind = when {
        direction == Direction.LOCAL -> SwitchKind.OTHER_ITEM
        otherLocal -> SwitchKind.DEVICE
        else -> SwitchKind.SERVER
    }

    /** Путь другой стороны для окна обзора: назначение или первый непустой источник; пусто — null. */
    fun otherPath(isSource: Boolean, destination: String, sources: List<String>): String? =
        if (isSource) destination.ifBlank { null } else sources.firstOrNull { it.isNotBlank() }

    /** Отложенное действие, ждущее доступа к общей памяти. */
    sealed class Pending {
        object None : Pending()
        data class Folder(val profileId: String, val isSource: Boolean) : Pending()
        data class Start(val profileId: String) : Pending()
        object Batch : Pending()
    }

    /** Что продолжить после выдачи доступа: папку, запуск, батч или ничего. */
    fun pending(folder: Pair<String, Boolean>?, start: String?, batch: Boolean): Pending = when {
        folder != null -> Pending.Folder(folder.first, folder.second)
        start != null -> Pending.Start(start)
        batch -> Pending.Batch
        else -> Pending.None
    }
}
