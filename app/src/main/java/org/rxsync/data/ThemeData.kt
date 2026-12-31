package org.rxsync.data

import org.json.JSONObject

/** Параметры оформления приложения: цвета и форма темы, поправки экрана «Внешний вид» и параметры
 * простого вида. */

/** Цвет с поправками: яркость, контраст (оба −100…100) и «чёрно-белый». */
data class ThemeTint(
    val color: Int,
    val brightness: Int = 0,
    val contrast: Int = 0,
    val mono: Boolean = false
)

/** Полосатый фон: шаг полос в dp, угол в градусах (0 — вертикальные), яркость полос в %. */
data class ThemeStripes(
    val enabled: Boolean = false,
    val step: Int = 12,
    val angle: Int = 45,
    val alpha: Int = 14
)

/** Шум на фоне: мелкие точки «соль-перец» без плиток и квадратов. */
data class ThemeNoise(
    val enabled: Boolean = false,
    val density: Int = 50,
    val alpha: Int = 16,
    val scale: Int = 1
)

/** Полные параметры одной темы. */
data class ThemeData(
    val kind: String = KIND_LIGHT,
    val bg: ThemeTint = ThemeTint(0xFFE2E5EA.toInt()),
    val cardBg: ThemeTint = ThemeTint(0xFFFFFFFF.toInt()),
    val accent: ThemeTint = ThemeTint(0xFFC62828.toInt()),
    val tagBorder: Int = 0,
    val tagAccent: Boolean = false,
    val cardAlpha: Int = 100,
    val cardRadius: Int = 12,
    val cardStroke: Int = 1,
    val shadowElevation: Int = 0,
    val itemShadowElevation: Int = 0,
    val shadowAlpha: Int = 0,
    val textShadowDx: Int = 0,
    val textShadowDy: Int = 0,
    val textShadowAlpha: Int = 0,
    val stripes: ThemeStripes = ThemeStripes(),
    val noise: ThemeNoise = ThemeNoise(),
    val matte: Int = 0,
    val folderAccent: Boolean = false,
    val monoStatus: Boolean = false,
    val bgGradient: Int = 0,
    val cardGradient: Int = 0,
    val gradientAngle: Int = 0,
    val textShadowTone: Int = 0,
    val contourEnabled: Boolean = false,
    val contourDx: Int = 2,
    val contourDy: Int = 2,
    val contourExpand: Int = 1,
    val contourAlpha: Int = 60,
    val oldRules: Boolean = false,
    val lightCardButtons: Boolean = false,
    val plain: Int = PLAIN_NONE,
    val btnStyle: Int = BTN_NORMAL
) {
    companion object {
        const val KIND_LIGHT = "light"
        const val KIND_DARK = "dark"

        const val PLAIN_NONE = 0
        const val PLAIN_TERMINAL = 1
        const val PLAIN_UTIL = 2
        const val BTN_NORMAL = 0
        const val BTN_RECT = 1
        const val BTN_SQUARE = 2
        const val BTN_LINK = 3

        /** Фон карточек по умолчанию для типа темы (если пользователь не выбрал свой). */
        fun defaultCardBg(kind: String): ThemeTint =
            if (kind == KIND_DARK) ThemeTint(0xFF1F1F22.toInt()) else ThemeTint(0xFFFFFFFF.toInt())

        val ORIGINAL = ThemeData(
            kind = KIND_LIGHT,
            bg = ThemeTint(0xFFE2E5EA.toInt()),
            cardBg = ThemeTint(0xFFFFFFFF.toInt()),
            accent = ThemeTint(0xFFC62828.toInt()),
            cardAlpha = 100,
            cardRadius = 12,
            cardStroke = 1
        )
        const val ORIGINAL_NAME = "Исходная"

        val DEFAULT_LIGHT = ORIGINAL.copy(
            cardRadius = 2,
            textShadowDx = 1,
            textShadowDy = 1,
            textShadowAlpha = 27
        )
        const val DEFAULT_LIGHT_NAME = "Светлая по умолчанию"

        val OLD_DARK = ThemeData(
            kind = KIND_DARK,
            bg = ThemeTint(0xFF151517.toInt()),
            cardBg = ThemeTint(0xFF1F1F22.toInt()),
            accent = ThemeTint(0xFFC62828.toInt()),
            tagBorder = 0,
            tagAccent = false,
            cardAlpha = 100,
            cardRadius = 12,
            cardStroke = 1,
            oldRules = true
        )
        const val OLD_DARK_NAME = "Неповторимая темная"

        val DARK_DEFAULT = ThemeData(
            kind = KIND_DARK,
            bg = ThemeTint(0xFF151517.toInt(), brightness = 5, contrast = 21),
            cardBg = ThemeTint(0xFF1F1F22.toInt(), brightness = -2, mono = true),
            accent = ThemeTint(0xFFC62828.toInt()),
            tagBorder = 0,
            tagAccent = false,
            cardAlpha = 50,
            cardRadius = 2,
            cardStroke = 1,
            textShadowDx = 1,
            textShadowDy = 1,
            textShadowAlpha = 18,
            stripes = ThemeStripes(enabled = false, step = 4, angle = 0, alpha = 6),
            contourEnabled = false,
            contourDx = 1,
            contourDy = 1,
            contourExpand = 0,
            contourAlpha = 31,
            oldRules = true
        )
        const val DARK_DEFAULT_NAME = "Темная по умолчанию"

        val DARK_DEFAULT_TEST = DARK_DEFAULT.copy(lightCardButtons = true)
        const val DARK_DEFAULT_TEST_NAME = "Темная по умолчанию Тест"

        val OLD_DARK_PLUS = OLD_DARK.copy(
            bg = ThemeTint(0xFF111113.toInt()),
            cardBg = ThemeTint(0xFF24242A.toInt()),
            textShadowDx = 2,
            textShadowDy = 2,
            textShadowAlpha = 45
        )
        const val OLD_DARK_PLUS_NAME = "Неповторимая темная+"

        /** Пункты списка готовых тем: «По умолчанию» и четыре цвета. */
        private val CHOICE_COLORS = listOf("", "синяя", "бирюзовая", "зеленая", "желтая")
        const val CHOICE_COUNT = 5

        private val ACCENTS_LIGHT = intArrayOf(0xFFC62828.toInt(), 0xFF008BD6.toInt(), 0xFF0BB3A7.toInt(), 0xFF24AB36.toInt(), 0xFFD4A20D.toInt())
        private val ACCENTS_DARK = intArrayOf(0xFFC62828.toInt(), 0xFF0090DE.toInt(), 0xFF26EDE0.toInt(), 0xFF24AB3A.toInt(), 0xFFEDB526.toInt())

        /** Готовая тема: база (светлая или тёмная по умолчанию) + цвет акцента. */
        fun themeFor(kind: String, choice: Int): ThemeData {
            val c = choice.coerceIn(0, CHOICE_COUNT - 1)
            if (kind == KIND_DARK) return DARK_DEFAULT.copy(accent = ThemeTint(ACCENTS_DARK[c]))
            return DEFAULT_LIGHT.copy(accent = ThemeTint(ACCENTS_LIGHT[c]))
        }

        const val SIMPLE_COUNT = 2

        /** Тема простого вида для типа [kind], варианта [variant] и вида кнопок [btnStyle]. */
        fun simple(kind: String, variant: Int, btnStyle: Int = BTN_LINK): ThemeData {
            val dark = kind == KIND_DARK
            val v = variant.coerceIn(0, SIMPLE_COUNT - 1)
            val bg: Int
            val card: Int
            val accent: Int
            if (v == 0) {
                // Терминал: чёрный экран и ярко-зелёный текст, как в консоли Linux (#33FF33).
                if (dark) {
                    bg = 0xFF000000.toInt(); card = 0xFF000000.toInt(); accent = 0xFF33FF33.toInt()
                } else {
                    bg = 0xFFFFFFFF.toInt(); card = 0xFFFFFFFF.toInt(); accent = 0xFF007A00.toInt()
                }
            } else {
                // Утилитарное: чёрный, белый и оттенки серого.
                if (dark) {
                    bg = 0xFF000000.toInt(); card = 0xFF111111.toInt(); accent = 0xFFDADADA.toInt()
                } else {
                    bg = 0xFFFFFFFF.toInt(); card = 0xFFF2F2F2.toInt(); accent = 0xFF1A1A1A.toInt()
                }
            }
            return ThemeData(
                kind = if (dark) KIND_DARK else KIND_LIGHT,
                bg = ThemeTint(bg),
                cardBg = ThemeTint(card),
                accent = ThemeTint(accent),
                cardAlpha = 100,
                cardRadius = 0,
                cardStroke = 1,
                monoStatus = v != 0,
                oldRules = dark,
                plain = v + 1,
                btnStyle = btnStyle.coerceIn(BTN_RECT, BTN_LINK)
            )
        }

        /** Имя готовой темы: «Светлая по умолчанию», «Темная синяя», «Светлая зеленая»… */
        fun themeName(kind: String, choice: Int): String {
            val c = choice.coerceIn(0, CHOICE_COUNT - 1)
            if (c == 0) return if (kind == KIND_DARK) DARK_DEFAULT_NAME else DEFAULT_LIGHT_NAME
            val word = if (kind == KIND_DARK) "Темная" else "Светлая"
            return word + " " + CHOICE_COLORS[c]
        }
    }
}
