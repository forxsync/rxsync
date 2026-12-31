package org.rxsync.ui

import org.rxsync.app.R
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.sync.RestoreRunner

/**
 * Окно «Выберите данные для расшифровки»: архивы шифрующих профилей, другие пути
 * из профилей (назначения и источники), папка на устройстве и подсказка.
 * Выбор пункта окна передаётся экрану: восстановление архива профиля, поиск
 * в папке профиля или выбор папки на устройстве.
 */
class DecryptSection(
    private val activity: SettingsActivity,
    /** Восстановление архива профиля (автопоиск по его назначению). */
    private val openProfile: (String) -> Unit,
    /** Восстановление с поиском в указанной папке профиля (устройство или сервер). */
    private val openAt: (String, String, Boolean) -> Unit,
    /** Выбор папки на устройстве. */
    private val pickFolder: () -> Unit
) {

    /** Что делать при выборе строки в окне «Выберите данные для расшифровки». */
    private class Action(
        val code: Int,
        val profileId: String = "",
        val path: String = "",
        val local: Boolean = true
    )

    /** Показать окно «Выберите данные для расшифровки». */
    fun show() {
        DecryptChoiceDialog.show(activity, CONFIRM_DECRYPT, entries().first)
    }

    /** Выбран пункт окна (номер пункта в [extra]): что открыть или какую папку выбрать. */
    fun onSelect(extra: String?) {
        val index = extra?.toIntOrNull() ?: return
        val act = entries().second.getOrNull(index) ?: return
        when (act.code) {
            DECRYPT_PROFILE -> openProfile(act.profileId)
            DECRYPT_PATH -> openAt(act.profileId, act.path, act.local)
            DECRYPT_FOLDER -> pickFolder()
        }
    }

    /**
     * Строки окна «Выберите данные для расшифровки»: архивы шифрующих профилей, другие
     * пути из профилей (назначения и источники), папка на устройстве и подсказка.
     * Вместе со строками возвращаются действия выбора — по ключу строки.
     */
    private fun entries(): Pair<List<DecryptChoiceDialog.Entry>, List<Action>> {
        val profiles = ProfileStore.all()
        val entries = ArrayList<DecryptChoiceDialog.Entry>()
        val actions = ArrayList<Action>()
        fun label(text: String, top: Int) {
            entries.add(DecryptChoiceDialog.Entry(DecryptChoiceDialog.KIND_LABEL, text, top = top))
        }
        fun note(text: String, top: Int) {
            entries.add(DecryptChoiceDialog.Entry(DecryptChoiceDialog.KIND_NOTE, text, top = top))
        }
        fun item(title: String, where: String, action: Action) {
            val key = actions.size.toString()
            actions.add(action)
            entries.add(DecryptChoiceDialog.Entry(DecryptChoiceDialog.KIND_ITEM, title, where, key))
        }

        // 1. Архивы шифрующих профилей.
        label(activity.getString(R.string.settings_restore_archives), 4)
        var anyArchive = false
        for (p in profiles) {
            if (!p.encrypt) continue
            for (c in RestoreRunner.candidates(p)) {
                anyArchive = true
                val title = Links.title(p) + (if (p.active) "" else activity.getString(R.string.settings_restore_inactive))
                val where = c.archiveDir + (if (c.local) "" else activity.getString(R.string.settings_restore_server))
                item(title, where, Action(DECRYPT_PROFILE, profileId = p.id))
            }
        }
        if (!anyArchive) note(activity.getString(R.string.settings_restore_no_archives), 4)

        // 2. Другие пути из профилей: назначения и источники.
        val otherRows = ArrayList<Triple<String, String, Action>>()
        val seen = HashSet<String>()
        fun addPath(p: Profile, title: String, path: String, remote: Boolean) {
            val key = (if (remote) "s|" else "l|") + path
            if (path.isBlank() || !seen.add(key)) return
            val where = path + (if (remote) activity.getString(R.string.settings_restore_server) else "")
            otherRows.add(Triple(title, where, Action(DECRYPT_PATH, p.id, path, !remote)))
        }
        for (p in profiles) {
            val title = Links.title(p) + (if (p.active) "" else activity.getString(R.string.settings_restore_inactive))
            val dest = p.destination.trim()
            if (dest.isNotEmpty()) {
                addPath(
                    p, activity.getString(R.string.settings_restore_at_dest, title), dest,
                    SettingsRules.destOnServer(p.direction)
                )
            }
            for (src in Links.sources(p)) {
                if (src.isBlank()) continue
                val remote = SettingsRules.sourceOnServer(p.direction, p.linkLeaderId.isNotEmpty())
                addPath(p, activity.getString(R.string.settings_restore_at_source, title), src.trim(), remote)
            }
        }
        if (otherRows.isNotEmpty()) {
            label(activity.getString(R.string.settings_restore_other), 14)
            for ((t, w, act) in otherRows) item(t, w, act)
        }

        // 3. Папка на устройстве.
        label(activity.getString(R.string.settings_restore_local), 14)
        item(
            activity.getString(R.string.restore_pick_folder),
            activity.getString(R.string.settings_restore_pick_note),
            Action(DECRYPT_FOLDER)
        )

        // 4. Подсказка.
        note(activity.getString(R.string.settings_restore_hint), 14)

        return entries to actions
    }

    companion object {
        /** Окно «Выберите данные для расшифровки». */
        const val CONFIRM_DECRYPT = "settings:decrypt"
        private const val DECRYPT_PROFILE = 1
        private const val DECRYPT_PATH = 2
        private const val DECRYPT_FOLDER = 3
    }
}
