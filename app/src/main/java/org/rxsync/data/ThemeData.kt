package org.rxsync.data

import org.json.JSONObject

/**
 * Параметры оформления приложения: цвета и форма темы, поправки экрана
 * «Внешний вид» и параметры простого вида.
 */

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

/**
 * Шум на фоне: мелкие точки «соль-перец» без плиток и квадратов.
 * [density] — доля точек в %, [alpha] — яркость (непрозрачность) точек в %,
 * [scale] — размер одной точки шума в пикселях экрана (1–4).
 */
data class ThemeNoise(
    val enabled: Boolean = false,
    val density: Int = 50,
    val alpha: Int = 16,
    val scale: Int = 1
)

/** Полные параметры одной темы. */
data class ThemeData(
    /** Тип темы: светлая или тёмная (от него зависит цвет текста и карточки). */
    val kind: String = KIND_LIGHT,
    val bg: ThemeTint = ThemeTint(0xFFE2E5EA.toInt()),
    /** Фон карточек профилей: настраивается отдельно от фона приложения. */
    val cardBg: ThemeTint = ThemeTint(0xFFFFFFFF.toInt()),
    val accent: ThemeTint = ThemeTint(0xFFC62828.toInt()),
    /** Окантовка меток на карточке: −100 — белая, 0 — серая, +100 — чёрная; при [tagAccent] — яркость акцента (−100 светлее, +100 темнее). */
    val tagBorder: Int = 0,
    /** Красить окантовку меток в акцентный цвет (тогда [tagBorder] — его яркость). */
    val tagAccent: Boolean = false,
    val cardAlpha: Int = 100,
    val cardRadius: Int = 12,
    val cardStroke: Int = 1,
    /** Высота тени карточки, dp. */
    val shadowElevation: Int = 0,
    /** Высота тени кнопок, меток и значков папок, dp. */
    val itemShadowElevation: Int = 0,
    /** Сила (плотность) тени в %. */
    val shadowAlpha: Int = 0,
    val textShadowDx: Int = 0,
    val textShadowDy: Int = 0,
    val textShadowAlpha: Int = 0,
    val stripes: ThemeStripes = ThemeStripes(),
    val noise: ThemeNoise = ThemeNoise(),
    /** Матовость карточки, %: непрозрачная заливка с мягким градиентом и светлым краем. */
    val matte: Int = 0,
    /** Красить иконки папок на карточке в акцентный цвет. */
    val folderAccent: Boolean = false,
    /** Обесцвечивать и нижний ряд — плашки статусов (когда включено «чёрно-белое»). */
    val monoStatus: Boolean = false,
    /** Градиент на основном фоне, % (0 — выключен). */
    val bgGradient: Int = 0,
    /** Градиент на фоне карточек, % (0 — выключен). */
    val cardGradient: Int = 0,
    /**
     * Направление градиента, градусы: 0 — светлее сверху, темнее снизу; 90 — светлее слева;
     * 180 — светлее снизу; 270 — светлее справа. Действует и на фон окна, и на карточки.
     */
    val gradientAngle: Int = 0,
    /** Тон тени текста: −100 — белая, 0 — сам подбирается по цвету текста, +100 — чёрная. */
    val textShadowTone: Int = 0,
    /** Второй слой под элементами (сдвинутый контур, виден только его выступ). */
    val contourEnabled: Boolean = false,
    val contourDx: Int = 2,
    val contourDy: Int = 2,
    /** Выступ слоя, dp. */
    val contourExpand: Int = 1,
    /** Плотность слоя, %. */
    val contourAlpha: Int = 60,
    /**
     * Старые правила оформления (как в 0.8.22): на тёмном фоне
     * акцент и заголовок не светлеют, тень текста не становится плотной белой,
     * неактивная карточка бледнее как раньше. Ставится теме «Неповторимая темная».
     */
    val oldRules: Boolean = false,
    /**
     * Светлые папки и круглые кнопки на карточках профиля в тёмной теме —
     * выглядят так же светло, как на светлой теме (для темы «Темная по умолчанию Тест»).
     */
    val lightCardButtons: Boolean = false,
    /**
     * Простой вид: 0 — выключен, [PLAIN_TERMINAL] — «Терминал» (зелёный текст на чёрном),
     * [PLAIN_UTIL] — «Утилитарное» (только чёрный, белый и серый).
     */
    val plain: Int = PLAIN_NONE,
    /**
     * Кнопки в простом виде: [BTN_RECT] — прямоугольные с рамкой, [BTN_SQUARE] — квадратные
     * с заливкой, [BTN_LINK] — без фона, подчёркнутый текст-ссылка. [BTN_NORMAL] — как обычно.
     */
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

        /** Исходный дизайн Rxsync — каким он был в 0.8.22 (сохраняется всегда). */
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

        /**
         * Светлое умолчание: «Исходная+квадратная+тени» — «Исходная» с квадратными углами
         * (2 dp) и мягкой тенью текста (сдвиг 1/1 dp, плотность 27 %, тон авто).
         * Снято с темы, сохранённой 20.12.2026.
         */
        val DEFAULT_LIGHT = ORIGINAL.copy(
            cardRadius = 2,
            textShadowDx = 1,
            textShadowDy = 1,
            textShadowAlpha = 27
        )
        const val DEFAULT_LIGHT_NAME = "Светлая по умолчанию"

        /**
         * Старая тёмная тема — какой приложение было в версии 0.8.22:
         * цвета из ночных ресурсов (фон #151517, карточка #1F1F22 с белой рамкой 30 %,
         * метки с белой рамкой 50 %, текст меток #C9CCD2, акцент #C62828, заголовок #9E1414,
         * плашки #81C784 / #EF5350 / #FFB74D / #9E9E9E), без теней, слоёв и градиентов.
         */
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

        /**
         * Тёмное умолчание — тема «Темная по умолчанию» (снята с «Тёмная кандидат на умолчание»,
         * сохранённой 20.12.2026): почти чёрный фон #080809, серые карточки #1C1C1C
         * с прозрачностью 50 %, квадратные углы 2 dp, мягкая тень текста 1/1 dp 18 %,
         * старые правила тёмной темы (акцент и заголовок не светлеют).
         */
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

        /** «Темная по умолчанию Тест»: то же, но папки и круглые кнопки на карточках светлее. */
        val DARK_DEFAULT_TEST = DARK_DEFAULT.copy(lightCardButtons = true)
        const val DARK_DEFAULT_TEST_NAME = "Темная по умолчанию Тест"

        /**
         * То же, что [OLD_DARK], но по правилам тёмной темы: фон и карточка разведены
         * (#111113 и #24242A), бренд и акцент на тёмном фоне светлеют в палитре,
         * тень текста — плотная светлая копия со сдвигом 2/2 dp, 45 %.
         */
        val OLD_DARK_PLUS = OLD_DARK.copy(
            bg = ThemeTint(0xFF111113.toInt()),
            cardBg = ThemeTint(0xFF24242A.toInt()),
            textShadowDx = 2,
            textShadowDy = 2,
            textShadowAlpha = 45
        )
        const val OLD_DARK_PLUS_NAME = "Неповторимая темная+"

        // ---------- готовые темы экрана «Внешний вид» ----------

        /** Пункты списка готовых тем: «По умолчанию» и четыре цвета. */
        /** Названия цветов для имён тем: «Светлая синяя», «Темная синяя» (без «ё»). */
        private val CHOICE_COLORS = listOf("", "синяя", "бирюзовая", "зеленая", "желтая")
        const val CHOICE_COUNT = 5

        /** Акценты светлых тем: красный, синий, бирюзовый, зеленый, желтый. */
        private val ACCENTS_LIGHT = intArrayOf(0xFFC62828.toInt(), 0xFF008BD6.toInt(), 0xFF0BB3A7.toInt(), 0xFF24AB36.toInt(), 0xFFD4A20D.toInt())
        /** Акценты тёмных тем. */
        private val ACCENTS_DARK = intArrayOf(0xFFC62828.toInt(), 0xFF0090DE.toInt(), 0xFF26EDE0.toInt(), 0xFF24AB3A.toInt(), 0xFFEDB526.toInt())

        /** Готовая тема: база (светлая или тёмная по умолчанию) + цвет акцента. */
        fun themeFor(kind: String, choice: Int): ThemeData {
            val c = choice.coerceIn(0, CHOICE_COUNT - 1)
            if (kind == KIND_DARK) return DARK_DEFAULT.copy(accent = ThemeTint(ACCENTS_DARK[c]))
            return DEFAULT_LIGHT.copy(accent = ThemeTint(ACCENTS_LIGHT[c]))
        }

        // ---------- простой вид (варианты) ----------

        /** Варианты простого вида: 0 — «Терминал», 1 — «Утилитарное». */
        const val SIMPLE_COUNT = 2

        /**
         * Тема простого вида для типа [kind], варианта [variant] (цвета) и [btnStyle]
         * (вид кнопок: [BTN_RECT], [BTN_SQUARE] или [BTN_LINK]; по умолчанию — ссылки).
         * Общее у всех вариантов: без теней, полос, шума, градиентов, второго слоя и
         * окантовок, карточки непрозрачные, с острыми углами (0 dp) и рамкой 1 dp;
         * значки папок чёрно-белые, без подложки; метки и плашки статусов без заливки и
         * рамки. Цвета — только чёрный, белый и серые (утилитарное) или зелёный текст на
         * чёрном, как в консоли Linux (терминал); для светлой и тёмной стороны они разные.
         */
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
