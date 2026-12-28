package org.rxsync.ui

import org.rxsync.data.Profile
import org.rxsync.data.ProfileSlot

/**
 * Запись формы профиля в профиль — без Android, чтобы порядок и состав полей
 * можно было проверить юнит-тестом на JVM. [EditProfileActivity.persist] сначала
 * сохраняет пароли и секреты (там нужен Android), затем вызывает эту запись.
 */
object ProfileCommit {

    /** Значения формы, которые переносятся в профиль при сохранении. */
    data class Form(
        /** Слоты профиля: существующие, изменённые в этой сессии и текущий. */
        val slots: LinkedHashMap<String, ProfileSlot>,
        /** Текущий слот (уже с посчитанным отпечатком FTP). */
        val cur: ProfileSlot,
        val name: String,
        val direction: String,
        val network: String,
        /** Профиль связан с ведущим: источники не хранятся, берутся у ведущего. */
        val follower: Boolean,
        val options: List<String>,
        val encrypt: Boolean,
        val deletePlain: Boolean,
        val schedEnabled: Boolean,
        val runAfterLeader: Boolean,
        val schedOwn: Boolean,
        /** Расписание профиля, уже в виде строки JSON ([org.rxsync.data.Schedule.format]). */
        val schedRows: String
    )

    /**
     * Слоты, которые пойдут в профиль: все сохранённые ([existingKeys]) и изменённые
     * ([touchedSlots]) плюс текущий [curKey] — даже если он новый. Остальные слоты,
     * затронутые только просмотром, не сохраняются.
     */
    fun savedSlots(
        sessionSlots: Map<String, ProfileSlot>,
        curKey: String,
        cur: ProfileSlot,
        existingKeys: Set<String>,
        touchedSlots: Set<String>
    ): LinkedHashMap<String, ProfileSlot> {
        val out = LinkedHashMap<String, ProfileSlot>()
        for ((k, v) in sessionSlots) {
            if (k == curKey || k in existingKeys || k in touchedSlots) out[k] = v
        }
        out[curKey] = cur
        return out
    }

    /** Переносит значения формы в профиль (кроме паролей — их сохраняет экран). */
    fun apply(profile: Profile, form: Form) {
        profile.slots = form.slots
        profile.name = form.name
        profile.direction = form.direction
        profile.network = form.network
        form.cur.applyTo(profile)
        // Источник связанного профиля — назначение ведущего: свои источники не хранятся.
        if (form.follower) profile.sources = emptyList()
        profile.sshRsyncPath = ProfileForm.sshRsyncPath(form.cur.sshRsyncPath)
        profile.options = form.options
        profile.optionsSet = true
        profile.encrypt = form.encrypt
        profile.deletePlain = form.deletePlain
        profile.schedEnabled = form.schedEnabled
        profile.runAfterLeader = form.runAfterLeader
        profile.schedOwn = form.schedOwn
        profile.schedRows = form.schedRows
    }
}
