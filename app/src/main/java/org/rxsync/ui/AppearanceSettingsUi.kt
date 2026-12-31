package org.rxsync.ui

import android.widget.LinearLayout

/** Блок «Внешний вид» на экране настроек: тема, готовые темы и поправки поверх выбранной темы
 * (отдельно для светлой и тёмной стороны). */
object AppearanceSettingsUi {

    /** [onChange] вызывается после каждого изменения; rebuild = true — перестроить блок целиком. */
    fun build(host: ThemedActivity, box: LinearLayout, onChange: (Boolean) -> Unit) {
        box.removeAllViews()
        val b = AppearanceBuild(host, box, onChange)

        AppearanceThemeSection.modeRow(b)
        AppearanceThemeSection.themeList(b)
        AppearanceThemeSection.simpleRow(b)
        if (!AppearanceAdvancedUi.spoiler(b)) return
        AppearanceAdvancedUi.reset(b)
        AppearanceAdvancedUi.mono(b)
        AppearanceAdvancedUi.stripes(b)
        AppearanceGradientUi.build(b)
        AppearanceCardUi.build(b)
    }
}
