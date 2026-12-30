package org.rxsync.ui

import android.widget.Toast
import org.rxsync.app.R
import org.rxsync.data.ProfileStore
import org.rxsync.util.Storage

/** Главный экран: доступ к папкам в общей памяти и отложенные действия до его получения. */

internal fun MainActivity.hasStorage(): Boolean = Storage.hasAccess(this)

/**
 * Запрос доступа к папкам в общей памяти: на Android 11 и новее — системный экран
 * «Доступ ко всем файлам», на Android 10 и ниже — обычный запрос разрешения на память.
 */
internal fun MainActivity.requestStorage() {
    if (Storage.needsAllFiles()) {
        StoragePrompt.show(this, MainActivity.CONFIRM_STORAGE)
    } else {
        Storage.requestLegacy(this, MainActivity.REQ_STORAGE)
    }
}

/** Отложенное действие отменено (нет доступа): сбрасываем его и показываем сообщение. */
internal fun MainActivity.clearPendingStorage(message: Int) {
    state.pendingFolder = null
    state.pendingStart = null
    state.pendingBatch = false
    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}

/** Возврат с экрана разрешений: доступ появился — продолжаем отложенное действие. */
internal fun MainActivity.resumePending() {
    if (!hasStorage()) return
    val folder = state.pendingFolder
    val start = state.pendingStart
    val batch = state.pendingBatch
    state.pendingFolder = null
    state.pendingStart = null
    state.pendingBatch = false
    when (val action = MainRules.pending(folder, start, batch)) {
        is MainRules.Pending.Folder -> ProfileStore.get(action.profileId)?.let { openFolder(it, action.isSource, null) }
        is MainRules.Pending.Start -> ProfileStore.get(action.profileId)?.let { MainRunUi.startSync(this, it) }
        MainRules.Pending.Batch -> MainBatchUi.startBatch(this)
        MainRules.Pending.None -> Unit
    }
}

