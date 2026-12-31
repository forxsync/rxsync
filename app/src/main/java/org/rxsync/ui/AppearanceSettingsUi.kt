package org.rxsync.ui

import android.widget.LinearLayout

/**
 * Блок «Внешний вид» на экране настроек: выбор темы (как в системе / светлая / темная),
 * список готовых тем и под спойлером «Дополнительные настройки темы» — сброс и поправки
 * поверх выбранной темы (чёрно-белое, полосатый фон, градиент, карточка профиля).
 * Поправки хранятся отдельно для светлой и тёмной стороны и применяются к выбранной теме.
 *
 * Общее состояние сборки и строки блока — в [AppearanceBuild]; тема, готовые темы и
 * простой вид — в [AppearanceThemeSection]; спойлер и поправки — в [AppearanceAdvancedUi],
 * [AppearanceGradientUi], [AppearanceCardUi].
 */
object AppearanceSettingsUi {

    /** [onChange] вызывается после каждого изменения; rebuild = true — перестроить блок целиком. */
    fun build(host: ThemedActivity, box: LinearLayout, onChange: (Boolean) -> Unit) {
        box.removeAllViews()
        val b = AppearanceBuild(host, box, onChange)

        // ---------- 1. Тема: как в системе / светлая / темная ----------
        AppearanceThemeSection.modeRow(b)
        // ---------- 2. Список готовых тем для этой стороны (светлой / тёмной) ----------
        AppearanceThemeSection.themeList(b)
        // ---------- 2а. Простой вид и «Терминал» ----------
        AppearanceThemeSection.simpleRow(b)
        // ---------- 3. Спойлер «Дополнительные настройки темы» ----------
        if (!AppearanceAdvancedUi.spoiler(b)) return
        // ---------- 4. Сброс ----------
        AppearanceAdvancedUi.reset(b)
        // ---------- 5. Чёрно-белое ----------
        AppearanceAdvancedUi.mono(b)
        // ---------- 6. Полосатый фон ----------
        AppearanceAdvancedUi.stripes(b)
        // ---------- 7. Градиент ----------
        AppearanceGradientUi.build(b)
        // ---------- 8. Карточка профиля ----------
        AppearanceCardUi.build(b)
    }
}
