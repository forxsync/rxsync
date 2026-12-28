package org.rxsync.ui

/**
 * Цвета, посчитанные из темы приложения.
 */
class Palette(
    val bg: Int,
    val card: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val accent: Int,
    /** Акцент до обесцвечивания «Чёрно-белым»: им красятся папки и окантовка меток по галке. */
    val accentPure: Int,
    val brand: Int,
    val accentBg: Int,
    val cardStroke: Int,
    val tagStroke: Int,
    val tagText: Int,
    val arrow: Int,
    val toolBg: Int,
    val ok: Int,
    val okBg: Int,
    val warn: Int,
    val warnBg: Int,
    val err: Int,
    val errBg: Int,
    val idle: Int,
    val idleBg: Int,
    /** Цвет текста на карточке (по яркости фона карточки, а не фона окна). */
    val cardTextPrimary: Int,
    val cardTextSecondary: Int,
    /** Цвет полос узорчатого фона (уже с нужной прозрачностью). */
    val stripe: Int,
    /** Матовая карточка/градиент: верх заливки (светлее), низ (темнее) и светлый край. */
    val cardTop: Int,
    val cardBottom: Int,
    val cardEdge: Int,
    /** Градиент на фоне окна: верх и низ. */
    val bgTop: Int,
    val bgBottom: Int,
    /** Включён ли градиент (матовая карточка или галка «Градиент»). */
    val cardGradient: Boolean,
    val dark: Boolean
)
