package org.rxsync.sync

import org.rxsync.data.Profile

/** Запуск профилей извне: широковещательный Intent (Tasker и подобные) и ярлыки. */
object ExternalRun {

    const val ACTION = "org.rxsync.app.action.RUN"

    /** Ярлыки приложения: своё действие, чтобы не смешивать их с внешним запуском. */
    const val SHORTCUT_ACTION = "org.rxsync.app.action.SHORTCUT"

    /** Код или имя профиля. */
    const val EXTRA_PROFILE = "profile"

    /** Запуск всех профилей, как по кнопке «▶» в шапке: "true", "1" или "yes". */
    const val EXTRA_BATCH = "batch"

    /** Признак ярлыков: случайное значение из настроек, чужое приложение его не знает. */
    const val EXTRA_SHORTCUT_TOKEN = "shortcutToken"

    /** Итог предохранителя при внешнем запуске. */
    enum class Guard { RUN, OVER, FAILED }

    /** Принимается ли запуск: внешний — по галке «Разрешить внешний запуск», ярлык — по признаку. */
    fun accept(action: String?, enabled: Boolean, tokenOk: Boolean): Boolean = when (action) {
        ACTION -> enabled
        SHORTCUT_ACTION -> tokenOk
        else -> false
    }

    /** Итог пробного прохода предохранителя: не удался — отмена, больше порога — отмена, иначе запуск. */
    fun guard(ok: Boolean, deleted: Int, limit: Int): Guard = when {
        !ok -> Guard.FAILED
        limit > 0 && deleted > limit -> Guard.OVER
        else -> Guard.RUN
    }

    fun wantBatch(value: String?): Boolean =
        value?.trim()?.lowercase() in setOf("true", "1", "yes")

    /** Профили по запросу: [batch] — все активные, кроме связанных ведомых; иначе один профиль
     * по коду или имени. Отключённые и не найденные не возвращаются. */
    fun pick(profiles: List<Profile>, profileKey: String?, batch: Boolean): List<Profile> {
        if (batch) return profiles.filter { it.active && it.linkLeaderId.isEmpty() }
        val key = profileKey?.trim().orEmpty()
        if (key.isEmpty()) return emptyList()
        val p = profiles.firstOrNull { it.id == key } ?: profiles.firstOrNull { it.name == key }
        return if (p != null && p.active) listOf(p) else emptyList()
    }
}
