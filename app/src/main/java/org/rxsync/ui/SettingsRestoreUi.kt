package org.rxsync.ui

import android.content.Intent

/** Настройки: переход к восстановлению архива и ответы окна обзора папок. */

// ---------- ответы окна обзора папок ----------



/** Восстановление с поиском в конкретной папке профиля (устройство или сервер). */
internal fun SettingsActivity.openRestoreAt(profileId: String, path: String, local: Boolean) {
    startActivity(
        Intent(this, RestoreActivity::class.java)
            .putExtra(RestoreActivity.EXTRA_PROFILE_ID, profileId)
            .putExtra(RestoreActivity.EXTRA_DIR, path)
            .putExtra(RestoreActivity.EXTRA_LOCAL, local)
    )
}
