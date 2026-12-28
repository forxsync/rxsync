package org.rxsync.ui

import org.rxsync.data.ThemeOverride

/**
 * Переходы поправок темы при нажатиях в блоке «Внешний вид» — без Android,
 * чтобы их можно было проверить юнит-тестом на JVM.
 */
object AppearanceState {

    /** Галка «Чёрно-белое»: при снятии сбрасывается и «метки статуса цветные». */
    fun setMono(o: ThemeOverride, on: Boolean): ThemeOverride =
        if (on) o.copy(mono = true) else o.copy(mono = false, statusesColored = null)

    /** Галка «Метки статуса оставить цветными». */
    fun setStatusesColored(o: ThemeOverride, on: Boolean): ThemeOverride =
        o.copy(statusesColored = on)

    /** Галка «Полосатый фон»: при включении шаг и яркость берутся из сохранённых или по умолчанию. */
    fun setStripes(o: ThemeOverride, on: Boolean): ThemeOverride =
        if (on) o.copy(
            stripesOn = true,
            stripesStep = (o.stripesStep ?: 4).coerceIn(1, 10),
            stripesAlpha = (o.stripesAlpha ?: 10).coerceIn(0, 30)
        ) else o.copy(stripesOn = false)

    /** Ползунки полосатого фона: шаг 1–10 dp и яркость 0–30 %. */
    fun setStripesValues(o: ThemeOverride, step: Int, alpha: Int): ThemeOverride =
        o.copy(
            stripesOn = true,
            stripesStep = step.coerceIn(1, 10),
            stripesAlpha = alpha.coerceIn(0, 30)
        )

    /**
     * Галка «Градиент»: при включении — только карточка, при выключении — оба вида
     * градиента выключены.
     */
    fun setGradient(o: ThemeOverride, on: Boolean, strength: Int, angle: Int): ThemeOverride =
        if (on) o.copy(
            gradientOn = true, gradientCard = true, gradientBg = false,
            gradientStrength = strength, gradientAngle = angle
        ) else o.copy(gradientOn = false, gradientCard = false, gradientBg = false)

    /** Правка градиента: карточка, фон, сила 5–100 %, угол 0–360°. */
    fun setGradientValues(
        o: ThemeOverride, card: Boolean, bg: Boolean, strength: Int, angle: Int
    ): ThemeOverride =
        o.copy(
            gradientOn = true, gradientCard = card, gradientBg = bg,
            gradientStrength = strength.coerceIn(5, 100),
            gradientAngle = angle.coerceIn(0, 360)
        )

    /** Одна галка на папки и окантовку меток. */
    fun setAccent(o: ThemeOverride, on: Boolean): ThemeOverride =
        o.copy(folderAccent = on, tagAccent = on)

    /** Ползунок яркости окантовки меток при включённом акценте, −100…100. */
    fun setAccentBrightness(o: ThemeOverride, v: Int): ThemeOverride =
        o.copy(folderAccent = true, tagAccent = true, tagBorder = v.coerceIn(-100, 100))

    /** Прозрачность карточки 0–100 % (0 — плотная) в хранимую плотность карточки. */
    fun cardAlphaFor(transparency: Int): Int = 100 - transparency.coerceIn(0, 100)

    /** Хранимая плотность карточки в прозрачность 0–100 % (100 — совсем прозрачная). */
    fun transparencyFor(cardAlpha: Int): Int = 100 - cardAlpha.coerceIn(0, 100)
}
