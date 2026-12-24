package org.rxsync.ui

import android.content.Context
import android.graphics.Color
import kotlin.math.roundToInt
import org.rxsync.app.R
import org.rxsync.data.Diag
import org.rxsync.data.ThemeData
import org.rxsync.data.ThemeOverride
import org.rxsync.data.ThemeTint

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

/**
 * Слой темы приложения: хранит действующую тему, считает палитру и подменяет
 * цвета ресурсов @color/… на лету (через [ThemeResources]).
 */
object AppTheme {

    /** Действующая тема: готовая тема из настроек с поправками или простой вид. */
    @Volatile
    private var effective: ThemeData? = null

    @Volatile
    private var sig: String = ""

    @Volatile
    private var palCache: Palette? = null
    @Volatile
    private var palTheme: ThemeData? = null

    /** Первичная загрузка темы при открытии экрана. */
    fun ensure(ctx: Context) {
        refresh(ctx)
    }

    // ---------- тема приложения: как в системе / светлая / тёмная, готовая тема, поправки ----------

    const val MODE_SYSTEM = "system"
    const val MODE_LIGHT = "light"
    const val MODE_DARK = "dark"
    const val MODE_SYSTEM_NAME = "Как в системе"
    const val MODE_LIGHT_NAME = "Светлая"
    const val MODE_DARK_NAME = "Темная"

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("rxsync_lab", Context.MODE_PRIVATE)

    /** Кнопка «Как в системе» / «Светлая» / «Тёмная». */
    fun mode(ctx: Context): String {
        val m = prefs(ctx).getString("theme_mode", MODE_SYSTEM) ?: MODE_SYSTEM
        return if (m == MODE_LIGHT || m == MODE_DARK) m else MODE_SYSTEM
    }

    fun setMode(ctx: Context, m: String) {
        prefs(ctx).edit().putString("theme_mode", m).apply()
        refresh(ctx)
    }

    /** Системная тема тёмная? */
    fun systemDark(ctx: Context): Boolean {
        val ui = ctx.applicationContext.resources.configuration.uiMode
        return (ui and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    /** Какая сторона темы действует: при «Как в системе» — по настройке телефона. */
    fun resolvedKind(ctx: Context): String {
        val m = mode(ctx)
        return when (m) {
            MODE_LIGHT -> ThemeData.KIND_LIGHT
            MODE_DARK -> ThemeData.KIND_DARK
            else -> if (systemDark(ctx)) ThemeData.KIND_DARK else ThemeData.KIND_LIGHT
        }
    }

    /** Выбранная готовая тема для стороны (0 — «По умолчанию» … 4 — «Желтая»). */
    fun choice(ctx: Context, kind: String): Int {
        val k = if (kind == ThemeData.KIND_DARK) "theme_choice_dark" else "theme_choice_light"
        return prefs(ctx).getInt(k, 0).coerceIn(0, ThemeData.CHOICE_COUNT - 1)
    }

    fun setChoice(ctx: Context, kind: String, choice: Int) {
        val k = if (kind == ThemeData.KIND_DARK) "theme_choice_dark" else "theme_choice_light"
        prefs(ctx).edit().putInt(k, choice.coerceIn(0, ThemeData.CHOICE_COUNT - 1)).apply()
        refresh(ctx)
    }

    /**
     * Галка «Простой вид» в «Настройках» → «Внешний вид»: утилитарное оформление
     * без украшений (по умолчанию выключена).
     */
    fun simpleOn(ctx: Context): Boolean = prefs(ctx).getBoolean("simple_on", false)

    fun setSimpleOn(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("simple_on", on).apply()
        refresh(ctx)
    }

    /** Галка «Терминал» в простом виде: чёрный экран и зелёный текст, как в консоли (по умолчанию выключена). */
    fun simpleTerm(ctx: Context): Boolean = prefs(ctx).getBoolean("simple_term", false)

    fun setSimpleTerm(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("simple_term", on).apply()
        refresh(ctx)
    }

    /** Поправки экрана «Внешний вид» для стороны темы (светлая / тёмная). */
    fun overrideFor(ctx: Context, kind: String): ThemeOverride {
        val k = if (kind == ThemeData.KIND_DARK) "ovr_dark" else "ovr_light"
        return ThemeOverride.fromJson(prefs(ctx).getString(k, "") ?: "")
    }

    fun setOverride(ctx: Context, kind: String, o: ThemeOverride?) {
        val k = if (kind == ThemeData.KIND_DARK) "ovr_dark" else "ovr_light"
        prefs(ctx).edit().putString(k, if (o == null || o.isEmpty()) "" else o.toJson().toString()).apply()
        refresh(ctx)
    }

    /** Тема, выбранная в настройках: готовая тема + поправки. */
    fun settingsTheme(ctx: Context): ThemeData {
        val kind = resolvedKind(ctx)
        val base = ThemeData.themeFor(kind, choice(ctx, kind))
        return overrideFor(ctx, kind).applyTo(base)
    }

    /**
     * Пересчитывает действующую тему и отпечаток [sig]. Вызывается при старте экранов
     * и после смены настроек внешнего вида.
     */
    fun refresh(ctx: Context) {
        // Сначала язык: от него зависит, какие тексты показывать (см. Tr).
        Lang.refresh(ctx)
        val simple = simpleOn(ctx)
        effective = if (simple) {
            // Сторона (светлая / тёмная) — по выбору «Как в системе / Светлая / Темная»;
            // вариант — «Терминал» (галка) или «Утилитарное»; кнопки — ссылки.
            ThemeData.simple(
                resolvedKind(ctx),
                if (simpleTerm(ctx)) 0 else 1,
                ThemeData.BTN_LINK
            )
        } else settingsTheme(ctx)
        val p = prefs(ctx)
        sig = mode(ctx) + "|" + p.getInt("theme_choice_light", 0) + "|" +
            p.getInt("theme_choice_dark", 0) + "|" +
            (p.getString("ovr_light", "") ?: "") + "|" + (p.getString("ovr_dark", "") ?: "") +
            "|simple=" + (if (simple) "1" else "0") + "|term=" + (if (simpleTerm(ctx)) "1" else "0") +
            "|" + resolvedKind(ctx) + "|lang=" + Lang.selected(ctx) + Lang.active(ctx)
    }

    /** Действующая тема (после [refresh] — выбранная в настройках или простой вид). */
    fun theme(): ThemeData = effective ?: ThemeData.ORIGINAL

    /** Отпечаток параметров: по нему экраны понимают, что тему нужно перерисовать. */
    fun sig(): String = sig

    // ---------- цветовые преобразования (чистая математика, без android.graphics) ----------

    fun r(c: Int): Int = (c shr 16) and 0xFF
    fun g(c: Int): Int = (c shr 8) and 0xFF
    fun b(c: Int): Int = c and 0xFF

    fun opaque(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r.coerceIn(0, 255)) shl 16) or ((g.coerceIn(0, 255)) shl 8) or b.coerceIn(0, 255)

    fun luma(c: Int): Int = (299 * r(c) + 587 * g(c) + 114 * b(c)) / 1000

    /** Смешивает цвета: f = 0 — [a], f = 1 — [b]. */
    fun blend(a: Int, b: Int, f: Float): Int {
        val k = f.coerceIn(0f, 1f)
        return opaque(
            (r(a) * (1 - k) + r(b) * k).roundToInt(),
            (g(a) * (1 - k) + g(b) * k).roundToInt(),
            (b(a) * (1 - k) + b(b) * k).roundToInt()
        )
    }

    fun withAlpha(c: Int, alpha: Int): Int =
        ((alpha.coerceIn(0, 255)) shl 24) or (c and 0x00FFFFFF)

    /** RGB → HSV: h 0…360, s 0…1, v 0…1. */
    fun rgbToHsv(c: Int): FloatArray {
        val rr = r(c) / 255f
        val gg = g(c) / 255f
        val bb = b(c) / 255f
        val max = maxOf(rr, gg, bb)
        val min = minOf(rr, gg, bb)
        val d = max - min
        var h = 0f
        if (d > 0f) {
            h = when (max) {
                rr -> 60f * (((gg - bb) / d) % 6f)
                gg -> 60f * (((bb - rr) / d) + 2f)
                else -> 60f * (((rr - gg) / d) + 4f)
            }
            if (h < 0f) h += 360f
        }
        val s = if (max == 0f) 0f else d / max
        return floatArrayOf(h, s, max)
    }

    /** HSV → RGB (альфа FF). */
    fun hsvToRgb(h: Float, s: Float, v: Float): Int {
        val hh = ((h % 360f) + 360f) % 360f
        val ss = s.coerceIn(0f, 1f)
        val vv = v.coerceIn(0f, 1f)
        val c = vv * ss
        val x = c * (1f - kotlin.math.abs((hh / 60f) % 2f - 1f))
        val m = vv - c
        var rr = 0f
        var gg = 0f
        var bb = 0f
        when ((hh / 60f).toInt()) {
            0 -> { rr = c; gg = x }
            1 -> { rr = x; gg = c }
            2 -> { gg = c; bb = x }
            3 -> { gg = x; bb = c }
            4 -> { rr = x; bb = c }
            else -> { rr = c; bb = x }
        }
        return opaque(
            ((rr + m) * 255f).roundToInt(),
            ((gg + m) * 255f).roundToInt(),
            ((bb + m) * 255f).roundToInt()
        )
    }

    /**
     * Применяет к цвету поправки: чёрно-белый → яркость → контраст.
     * Яркость и контраст работают по шкале V (0…1): яркость сдвигает на ±0.5,
     * контраст растягивает вокруг 0.5.
     */
    fun adjust(t: ThemeTint): Int {
        var base = t.color or (0xFF shl 24)
        if (t.mono) {
            val l = luma(base)
            base = opaque(l, l, l)
        }
        val hsv = rgbToHsv(base)
        var v = hsv[2]
        if (t.brightness != 0) v = (v + t.brightness / 100f * 0.5f).coerceIn(0f, 1f)
        if (t.contrast != 0) {
            val k = 1f + t.contrast / 100f
            v = (0.5f + (v - 0.5f) * k).coerceIn(0f, 1f)
        }
        return hsvToRgb(hsv[0], hsv[1], v)
    }

    // ---------- палитра ----------

    fun paletteFor(t: ThemeData): Palette {
        // «Чёрно-белый» у основного фона — всё приложение серое (кроме плашек статусов,
        // для них своя галка «Нижний ряд тоже»); у акцента — серым становится всё,
        // что красится акцентом: кнопки, папки, ссылки.
        val globalMono = t.bg.mono
        fun gray(c: Int): Int { val l = luma(c); return opaque(l, l, l) }

        val bg = adjust(t.bg)
        val cardRaw = adjust(t.cardBg)
        val card = if (t.cardBg.mono || globalMono) gray(cardRaw) else cardRaw
        val accRaw = adjust(t.accent)

        // Тёмный фон или светлый — решает яркость самого цвета фона, а не название типа.
        val dark = luma(bg) < 128
        // Правило тёмной темы: на тёмном фоне акцент чуть светлее заданного, а заголовок
        // (бренд) — светлее акцента. На светлом всё как было: бренд темнее акцента.
        // У темы со старыми правилами (0.8.22) этих поправок нет.
        val old = t.oldRules
        val accBase = if (dark && !old) blend(accRaw, 0xFFFFFFFF.toInt(), 0.10f) else accRaw
        // Акцент без обесцвечивания: им красятся папки и окантовка меток, когда включена
        // галка «Папки на карточке и окантовку меток красить в акцентный цвет» — в том числе
        // при включённом «Чёрно-белом».
        val accPure = accBase
        val acc = if (t.accent.mono || globalMono) gray(accRaw) else accBase
        // Простой вид: «Терминал» — зелёный текст, «Утилитарное» — белый/чёрный без оттенков.
        val plain = t.plain
        val textPrimary = when (plain) {
            ThemeData.PLAIN_TERMINAL -> if (dark) 0xFF33FF33.toInt() else 0xFF007A00.toInt()
            ThemeData.PLAIN_UTIL -> if (dark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
            else -> if (dark) 0xFFE8E8EA.toInt() else 0xFF1B1B1D.toInt()
        }
        val textSecondary = blend(textPrimary, bg, 0.38f)
        val cardDark = luma(card) < 128
        val cardTextPrimary = when (plain) {
            ThemeData.PLAIN_TERMINAL -> if (cardDark) 0xFF33FF33.toInt() else 0xFF007A00.toInt()
            ThemeData.PLAIN_UTIL -> if (cardDark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
            else -> if (cardDark) 0xFFE8E8EA.toInt() else 0xFF1B1B1D.toInt()
        }
        val cardTextSecondary = blend(cardTextPrimary, card, 0.38f)
        // Название программы в шапке: на тёмном фоне при «Чёрно-белом» серый акцент
        // давал тёмно-серую надпись на чёрном — делаем её белой.
        // В простом виде название — ровно цветом акцента, без примесей.
        val brand = if (plain != ThemeData.PLAIN_NONE) acc else when {
            dark && globalMono -> 0xFFFFFFFF.toInt()
            dark && !old -> blend(acc, 0xFFFFFFFF.toInt(), 0.20f)
            else -> blend(acc, 0xFF000000.toInt(), 0.20f)
        }

        // Плашки статусов (нижний ряд карточки): серые только по галке «Нижний ряд тоже».
        val monoPlates = t.monoStatus
        fun sem(c: Int): Int = if (monoPlates) gray(c) else c
        // На тёмном фоне плашки — как в старой ночной теме (светлее): #81C784, #FFB74D,
        // #EF5350, #9E9E9E; на светлом — прежние тёмные #2E7D32, #B26A00, #C62828, #757575.
        val ok = sem(if (dark) 0xFF81C784.toInt() else 0xFF2E7D32.toInt())
        val warn = sem(if (dark) 0xFFFFB74D.toInt() else 0xFFB26A00.toInt())
        val err = sem(if (dark) 0xFFEF5350.toInt() else 0xFFC62828.toInt())
        val idle = sem(if (dark) 0xFF9E9E9E.toInt() else 0xFF757575.toInt())

        val stripeAlpha = t.stripes.alpha.coerceIn(0, 100) * 255 / 100

        // Матовость карточки и галка «Градиент»: непрозрачная заливка с мягким
        // вертикальным градиентом (светлее сверху, темнее снизу) и светлым краем.
        val matte = t.matte.coerceIn(0, 100)
        val cgrad = t.cardGradient.coerceIn(0, 100)
        val cardGradient = matte > 0 || cgrad > 0
        val topK = (0.14f * matte / 100f + 0.16f * cgrad / 100f).coerceAtMost(0.6f)
        val botK = (0.20f * matte / 100f + 0.22f * cgrad / 100f).coerceAtMost(0.7f)
        val cardTop = if (cardGradient) blend(card, 0xFFFFFFFF.toInt(), topK) else card
        val cardBottom = if (cardGradient) blend(card, 0xFF000000.toInt(), botK) else card
        val cardStrokeColor = withAlpha(textPrimary, 77)
        val cardEdge = if (cardGradient) blend(card, 0xFFFFFFFF.toInt(), (0.38f * matte / 100f + 0.2f * cgrad / 100f).coerceAtMost(0.6f)) else cardStrokeColor

        // Градиент на основном фоне окна.
        val bgrad = t.bgGradient.coerceIn(0, 100)
        val bgTop = if (bgrad > 0) blend(bg, 0xFFFFFFFF.toInt(), 0.16f * bgrad / 100f) else bg
        val bgBottom = if (bgrad > 0) blend(bg, 0xFF000000.toInt(), 0.22f * bgrad / 100f) else bg

        return Palette(
            bg = bg,
            card = card,
            textPrimary = textPrimary,
            textSecondary = textSecondary,
            accent = acc,
            accentPure = accPure,
            brand = brand,
            accentBg = withAlpha(acc, 31),
            cardStroke = cardStrokeColor,
            tagStroke = tagBorderColor(t.tagBorder, t.tagAccent, if (t.tagAccent) accPure else acc),
            tagText = textSecondary,
            arrow = textSecondary,
            toolBg = withAlpha(textPrimary, 31),
            ok = ok, okBg = withAlpha(ok, 26),
            warn = warn, warnBg = withAlpha(warn, 26),
            err = err, errBg = withAlpha(err, 26),
            idle = idle, idleBg = withAlpha(idle, 26),
            cardTextPrimary = cardTextPrimary,
            cardTextSecondary = cardTextSecondary,
            stripe = withAlpha(textPrimary, stripeAlpha),
            cardTop = cardTop,
            cardBottom = cardBottom,
            cardEdge = cardEdge,
            bgTop = bgTop,
            bgBottom = bgBottom,
            cardGradient = cardGradient,
            dark = dark
        )
    }

    /**
     * Цвет окантовки меток: без акцента — от белого (−100) через серый (0) к чёрному (+100);
     * с акцентом — сам акцент, светлее (−100) или темнее (+100).
     */
    fun tagBorderColor(value: Int, accent: Boolean, acc: Int): Int {
        val v = value.coerceIn(-100, 100)
        if (accent) {
            return if (v < 0) blend(acc, 0xFFFFFFFF.toInt(), -v / 100f)
            else blend(acc, 0xFF000000.toInt(), v / 100f)
        }
        val gray = 0xFF808080.toInt()
        val t = (v + 100) / 200f
        return if (t < 0.5f) blend(0xFFFFFFFF.toInt(), gray, t * 2f)
        else blend(gray, 0xFF000000.toInt(), (t - 0.5f) * 2f)
    }

    fun palette(): Palette {
        val t = theme()
        if (palTheme == t) palCache?.let { return it }
        val p = paletteFor(t)
        palCache = p
        palTheme = t
        return p
    }

    /**
     * Цвет значков папок и значков сети в обзоре: тот же, что у папок на карточке —
     * по галке «Иконки папок… в акцентный цвет» акцент (и в чёрно-белом режиме тоже),
     * в чёрно-белом без галки — серый.
     */
    fun folderTintColor(blue: Boolean): Int {
        val s = theme()
        val p = palette()
        val mono = s.bg.mono || s.accent.mono
        val raw = if (blue) 0xFF3E8FD6.toInt() else 0xFFD9A441.toInt()
        // В простом виде значки папок чёрно-белые (белые на тёмном, чёрные на светлом).
        if (s.plain != ThemeData.PLAIN_NONE) return p.textPrimary
        if (s.folderAccent) return p.accentPure
        if (mono) {
            val l = luma(raw)
            return opaque(l, l, l)
        }
        return raw
    }

    /** Цвет для ресурса @color/… из темы; null — ресурс не подменяется. */
    fun colorFor(id: Int): Int? {
        val p = palette()
        return when (id) {
            R.color.bg_light, R.color.bg_dark -> p.bg
            R.color.accent -> p.accent
            R.color.accent_bg -> p.accentBg
            R.color.brand -> p.brand
            R.color.text_light, R.color.text_dark -> p.textPrimary
            R.color.lab_text_primary -> p.textPrimary
            R.color.lab_text_secondary -> p.textSecondary
            R.color.card_bg -> p.card
            R.color.card_stroke -> p.cardStroke
            R.color.tag_stroke -> p.tagStroke
            R.color.tag_text -> p.tagText
            R.color.arrow_color -> p.arrow
            R.color.tool_circle_bg -> p.toolBg
            R.color.button_bg -> p.toolBg
            R.color.plate_ok_text -> p.ok
            R.color.plate_ok_bg -> p.okBg
            R.color.plate_warn_text -> p.warn
            R.color.plate_warn_bg -> p.warnBg
            R.color.plate_err_text -> p.err
            R.color.plate_err_bg -> p.errBg
            R.color.plate_idle_text -> p.idle
            R.color.plate_idle_bg -> p.idleBg
            else -> null
        }
    }

    /**
     * Направление градиента (0–360°, по часовой от «светлее сверху») в ориентацию
     * GradientDrawable — для карточек и всплывающих окон: ближайшее из 8 направлений.
     */
    fun gradientOrientation(deg: Int): android.graphics.drawable.GradientDrawable.Orientation {
        val d = ((deg % 360) + 360) % 360
        return when ((d + 22) / 45 % 8) {
            0 -> android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM
            1 -> android.graphics.drawable.GradientDrawable.Orientation.TL_BR
            2 -> android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT
            3 -> android.graphics.drawable.GradientDrawable.Orientation.BL_TR
            4 -> android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP
            5 -> android.graphics.drawable.GradientDrawable.Orientation.BR_TL
            6 -> android.graphics.drawable.GradientDrawable.Orientation.RIGHT_LEFT
            else -> android.graphics.drawable.GradientDrawable.Orientation.TR_BL
        }
    }

    /** Цвет #RRGGBB для журнала и подписей. */
    fun hex6(c: Int): String = String.format("#%06X", c and 0x00FFFFFF)

    /** Цвет #AARRGGBB. */
    fun hex8(c: Int): String = String.format("#%08X", c)

    // ---------- тень текста ----------

    /**
     * Цвет тени для цвета текста. Без тон-поправки (tone = 0) тень подбирается сама:
     * у чёрного текста — средне-серая, у белого — светло-серая, у цветного — темнее
     * своего оттенка. Ползунок «Тон тени текста» сдвигает её к белому (−100) или чёрному (+100).
     */
    fun textShadowColorFor(textColor: Int, alphaPct: Int, tone: Int, onDark: Boolean = false): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(textColor or 0xFF000000.toInt(), hsv)
        var base: Int
        if (hsv[1] < 0.18f) {
            base = when {
                hsv[2] < 0.4f -> 0xFF6E6E6E.toInt()
                // На тёмном фоне у светлого текста тень — белая копия, а не серая.
                hsv[2] > 0.7f -> if (onDark) 0xFFFFFFFF.toInt() else 0xFFC9C9C9.toInt()
                else -> if (onDark) 0xFFFFFFFF.toInt() else 0xFF9E9E9E.toInt()
            }
        } else if (onDark && hsv[2] >= 0.4f) {
            // Цветной текст на тёмном: тень светлее и бледнее самого текста.
            hsv[2] = (hsv[2] * 1.05f + 0.10f).coerceAtMost(1f)
            hsv[1] = (hsv[1] * 0.9f).coerceAtMost(1f)
            base = blend(Color.HSVToColor(hsv), 0xFFFFFFFF.toInt(), 0.30f)
        } else {
            hsv[2] = (hsv[2] * 0.62f).coerceAtLeast(0.12f)
            hsv[1] = (hsv[1] * 1.05f).coerceAtMost(1f)
            base = Color.HSVToColor(hsv)
        }
        val tn = tone.coerceIn(-100, 100)
        if (tn > 0) base = blend(base, 0xFF000000.toInt(), tn / 100f)
        else if (tn < 0) base = blend(base, 0xFFFFFFFF.toInt(), -tn / 100f)
        val a = alphaPct.coerceIn(0, 100) * 255 / 100
        return withAlpha(base, a)
    }

    /** Ставит тень из темы одному TextView; при плотности 0 — снимает тень. */
    fun applyTextShadow(tv: android.widget.TextView, density: Float) {
        val s = theme()
        val a = s.textShadowAlpha.coerceIn(0, 100)
        if (a <= 0) {
            tv.setShadowLayer(0f, 0f, 0f, 0)
            return
        }
        val dx = s.textShadowDx * density
        val dy = s.textShadowDy * density
        if (palette().dark && !s.oldRules) {
            // Тёмный фон: тень светлая, плотная и почти без размытия — буква выглядит
            // двойной (чёткая светлая копия чуть правее и ниже). Широкое размытие на
            // тёмном фоне даёт «пухлые», расплывчатые буквы.
            val dense = (a * 3 / 2 + 20).coerceIn(0, 100)
            tv.setShadowLayer(
                Math.max(1f, 0.6f * density),
                dx, dy,
                textShadowColorFor(tv.currentTextColor, dense, s.textShadowTone, onDark = true)
            )
        } else {
            tv.setShadowLayer(
                Math.max(1f, 1.5f * density),
                dx, dy,
                textShadowColorFor(tv.currentTextColor, a, s.textShadowTone)
            )
        }
    }

    // ---------- тени карточки, кнопок, меток и папок ----------

    /** Цвет тени по силе из темы: в темной теме — светлая (свечение), в светлой — чёрная. */
    fun shadowColorFor(pct: Int, dark: Boolean): Int {
        val p = pct.coerceIn(0, 100)
        return if (dark) Color.argb((110f * p / 100f).roundToInt(), 255, 255, 255)
        else Color.argb((170f * p / 100f).roundToInt(), 0, 0, 0)
    }

    /**
     * Тень по высоте (dp) через elevation + собственный контур (roundRect или овал).
     * Контур рисуем сами: у фона-фигуры он бывает без скругления, и тень пропадает.
     */
    fun applyShadow(
        v: android.view.View,
        density: Float,
        elevationDp: Int,
        radiusPx: Float,
        oval: Boolean = false
    ) {
        val s = theme()
        val pal = palette()
        v.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: android.view.View, outline: android.graphics.Outline) {
                if (view.width == 0 || view.height == 0) return
                if (oval) outline.setOval(0, 0, view.width, view.height)
                else outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
            }
        }
        v.clipToOutline = false
        v.elevation = elevationDp.coerceAtLeast(0) * density
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            val c = shadowColorFor(s.shadowAlpha, pal.dark)
            v.outlineSpotShadowColor = c
            v.outlineAmbientShadowColor = c
        }
        v.invalidateOutline()
        if (elevationDp > 0 && s.shadowAlpha > 0) unclip(v)
    }

    /**
     * Снимает обрезание тени у родителей вверх по дереву. Списки и прокрутку
     * не трогаем: иначе их содержимое при листании вылезает за свои границы.
     */
    fun unclip(v: android.view.View) {
        // Снимаем обрезание только у контейнеров, помеченных в разметке тегом
        // «themeunclip» (карточка профиля, верхняя строка).
        // Списки, прокрутку и корень экрана не трогаем: иначе содержимое при
        // листании вылезает за свои границы и наезжает на соседние блоки.
        var p = v.parent
        var depth = 0
        while (p is android.view.ViewGroup && depth++ < 8) {
            if (p.tag == "themeunclip") p.clipChildren = false
            p = p.parent
        }
    }

    /** Тень карточки (высота shadowElevation) — по контуру фона-фигуры или скруглению темы. */
    fun applyCardShadow(v: android.view.View, density: Float) {
        val s = theme()
        val shape = ThemeResources.shapeOf(v.background)
        applyShadow(
            v, density, s.shadowElevation,
            shape?.radiusPx ?: (s.cardRadius * density), shape?.oval == true
        )
    }

    /** Тень элемента (кнопки, метки, плашки, папки) высотой itemShadowElevation. */
    fun applyItemShadow(v: android.view.View, density: Float, radiusDp: Int = -100) {
        val s = theme()
        val shape = ThemeResources.shapeOf(v.background)
        val r = shape?.radiusPx ?: ((if (radiusDp == -100) s.cardRadius else radiusDp) * density)
        applyShadow(v, density, s.itemShadowElevation, r, shape?.oval == true)
    }

    // ---------- второй слой под элементами (сдвинутый контур) ----------

    /**
     * Второй слой: под фоном-фигурой рисуется такой же контур, сдвинутый на (dx, dy)
     * и расширенный на expand; виден только его выступ. Цвет — акцент у карточек,
     * кнопок и папок, цвет текста у меток и плашек.
     */
    fun applyContour(v: android.view.View, density: Float) {
        val cur = v.background
        val shape = ThemeResources.shapeOf(cur)
        // Снять ранее поставленный слой, если он был.
        val base: android.graphics.drawable.Drawable? =
            if (cur is ContourDrawable) cur.base else cur
        fun clear() {
            if (cur is ContourDrawable) v.background = base
            restoreContourPadding(v)
        }
        if (shape == null || shape.contourColor == 0) {
            clear()
            return
        }
        val s = theme()
        val alpha = s.contourAlpha.coerceIn(0, 100)
        if (!s.contourEnabled || alpha <= 0 || shape.radiusPx < 0f) {
            clear()
            return
        }
        val expand = s.contourExpand.coerceIn(0, 4) * density
        val dx = s.contourDx.coerceIn(0, 8) * density
        val dy = s.contourDy.coerceIn(0, 8) * density
        if (dx == 0f && dy == 0f && expand == 0f) {
            clear()
            return
        }
        // Тень — всегда в цвет самого объекта: на светлом фоне темнее, на тёмном светлее.
        val color = withAlpha(shadowOf(shape.contourColor, surfaceDark(v)), alpha * 255 / 100)
        if (base != null) {
            // Второй слой рисуется внутри границ вида, поэтому вид получает те же
            // отступы, на которые ужата основная фигура: содержимое остаётся на месте.
            val layer = ContourDrawable(base, color, shape.radiusPx, shape.oval, dx, dy, expand)
            v.background = layer
            setContourPadding(v, layer.padLeft, layer.padTop, layer.padRight, layer.padBottom)
        }
    }

    /**
     * Цвет тени по цвету объекта: на светлом фоне — темнее, на тёмном — светлее.
     * Оттенок остаётся тем же, меняется только светлота.
     */
    fun shadowOf(objectColor: Int, onDark: Boolean): Int {
        val c = (objectColor and 0x00FFFFFF) or 0xFF000000.toInt()
        return if (onDark) blend(c, 0xFFFFFFFF.toInt(), 0.22f)
        else blend(c, 0xFF000000.toInt(), 0.30f)
    }

    /**
     * Тёмная ли поверхность под видом: у элементов на карточке — сама карточка,
     * у карточки и всего остального — основной фон. Смотрим вверх по родителям
     * до первой карточки (вид с фоном-карточкой).
     */
    private fun surfaceDark(v: android.view.View): Boolean {
        var p: android.view.ViewParent? = v.parent
        var depth = 0
        while (p != null && depth++ < 12) {
            val view = p as? android.view.View
            if (view != null) {
                val sh = ThemeResources.shapeOf(view.background)
                if (sh != null && sh.cardShadow) {
                    val cs: IntArray? = sh.colors
                    val c: Int = if (cs != null && cs.isNotEmpty()) cs[0]
                    else (sh.color?.defaultColor ?: 0)
                    return luma(c) < 128
                }
            }
            p = p.parent
        }
        return palette().dark
    }

    /** Отступы видов с вторым слоем до добавки (запоминаются один раз на вид). */
    private val contourPadding = java.util.WeakHashMap<android.view.View, IntArray>()

    private fun setContourPadding(v: android.view.View, l: Int, t: Int, r: Int, b: Int) {
        val orig = contourPadding[v]
            ?: intArrayOf(v.paddingLeft, v.paddingTop, v.paddingRight, v.paddingBottom)
                .also { contourPadding[v] = it }
        val nl = orig[0] + l
        val nt = orig[1] + t
        val nr = orig[2] + r
        val nb = orig[3] + b
        if (v.paddingLeft != nl || v.paddingTop != nt || v.paddingRight != nr || v.paddingBottom != nb) {
            v.setPadding(nl, nt, nr, nb)
        }
    }

    private fun restoreContourPadding(v: android.view.View) {
        val orig = contourPadding.remove(v) ?: return
        if (v.paddingLeft != orig[0] || v.paddingTop != orig[1] ||
            v.paddingRight != orig[2] || v.paddingBottom != orig[3]) {
            v.setPadding(orig[0], orig[1], orig[2], orig[3])
        }
    }

    // ---------- подмена статических цветов из разметки ----------

    /**
     * Цвета в разметке (@color/lab_text_primary и т. п.) берутся из ресурсов напрямую
     * и не видят тему приложения. Здесь они заменяются на цвета палитры по совпадению
     * с исходными значениями из colors.xml.
     */
    fun mapStaticColor(c: Int): Int? {
        val pal = palette()
        val rgb = c and 0x00FFFFFF
        return when (rgb) {
            0x1B1B1D -> pal.textPrimary
            0x6B6F78 -> pal.textSecondary
            0xC62828 -> pal.accent
            0x9E1414 -> pal.brand
            0x2E7D32 -> pal.ok
            0xB26A00 -> pal.warn
            0x757575 -> pal.idle
            0xE8E8EA -> pal.textPrimary
            0x000000 -> pal.textPrimary
            else -> null
        }
    }

    /** Окраска вида не обязательна: не поддержал свойство — вид остаётся как есть. */
    private inline fun tryTint(body: () -> Unit) {
        try {
            body()
        } catch (ignored: Exception) {
        }
    }

    /** Перекрашивает текст и значки вида по палитре. */
    private fun recolor(v: android.view.View) {
        val t = theme()
        val pal = palette()
        val plain = t.plain != ThemeData.PLAIN_NONE
        val square = plain && t.btnStyle == ThemeData.BTN_SQUARE
        val link = plain && t.btnStyle == ThemeData.BTN_LINK
        if (v is android.widget.Button) {
            // Кнопка AppCompat красит фон цветом темы (backgroundTint) и затирает нашу фигуру — снимаем.
            tryTint { v.backgroundTintList = null }
            // Простой вид: квадратная кнопка с заливкой — текст цветом фона, кнопка-ссылка —
            // подчёркнутый текст акцентом. Иначе — как обычно, текст акцентом.
            val want = if (square) pal.bg else pal.accent
            if (v.currentTextColor != want) v.setTextColor(want)
            val flags = v.paintFlags
            val nf = if (link) flags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
                else flags and android.graphics.Paint.UNDERLINE_TEXT_FLAG.inv()
            if (nf != flags) v.paintFlags = nf
        } else if (v is android.widget.EditText && plain) {
            // Поля ввода в простом виде: текст цветом текста темы (в «Терминале» — зелёный),
            // подсказка и линия под полем — цветом акцента, а не системным серым.
            val txt = pal.textPrimary
            if (v.currentTextColor != txt) v.setTextColor(txt)
            v.setHintTextColor(withAlpha(txt, 150))
            val tint = android.content.res.ColorStateList.valueOf(pal.accent)
            tryTint { if (v.backgroundTintList != tint) v.backgroundTintList = tint }
        } else if (v is android.widget.TextView) {
            val cur = v.currentTextColor
            val mapped = mapStaticColor(cur)
            if (mapped != null && mapped != cur) v.setTextColor(withAlpha(mapped, (cur ushr 24) and 0xFF))
        }
        // Язык приложения, не русский: текст и подсказка надписи заменяются переводом из словаря.
        if (v is android.widget.TextView) Tr.applyText(v)
        if (v is android.widget.ImageView) {
            val tint = v.imageTintList
            if (tint != null) {
                val cur = tint.defaultColor
                var mapped = mapStaticColor(cur)
                // Значок на кнопке-запуске (круглая с заливкой в обычной теме): в простом виде
                // на квадратной кнопке с заливкой — цветом фона, на остальных — акцентом.
                val ps = (v.parent as? android.view.View)?.let { ThemeResources.shapeOf(it.background) }
                if (ps != null && ps.btn) mapped = if (square) pal.bg else pal.accent
                if (mapped != null && mapped != cur) {
                    v.imageTintList = android.content.res.ColorStateList.valueOf(mapped)
                }
            }
        }
    }

    /** Фон-фигура из разметки (помечен тегом «themebg:имя»): пересоздаём из темы. */
    private fun refixBackground(v: android.view.View) {
        val tag = v.tag
        if (tag is String && tag.startsWith("themebg:")) {
            val res = when (tag.removePrefix("themebg:")) {
                "card_bg" -> R.drawable.card_bg
                "tag_bg" -> R.drawable.tag_bg
                "folder_box_gold" -> R.drawable.folder_box_gold
                "folder_box_blue" -> R.drawable.folder_box_blue
                "plate_ok" -> R.drawable.plate_ok
                "plate_err" -> R.drawable.plate_err
                "plate_warn" -> R.drawable.plate_warn
                "plate_idle" -> R.drawable.plate_idle
                "theme_btn_bg" -> R.drawable.theme_btn_bg
                "circle_add" -> R.drawable.circle_add
                "circle_run" -> R.drawable.circle_run
                "circle_tool" -> R.drawable.circle_tool
                else -> 0
            }
            if (res != 0) v.setBackgroundResource(res)
        }
    }

    /** Полный проход по виду: цвета, фоны, второй слой, тени, тень текста. */
    fun applyShadows(v: android.view.View, density: Float, allowed: Boolean) {
        refixBackground(v)
        recolor(v)
        if (v is android.widget.Spinner) {
            tryTint {
                v.setPopupBackgroundDrawable(popupBackground(density))
                val a = v.adapter
                if (a != null && a !is ThemedSpinnerAdapter && a !is ThemedSpinnerArrayAdapter) {
                    // Подмена адаптера сбрасывает выбранный пункт на первый — возвращаем как был.
                    val pos = v.selectedItemPosition
                    v.adapter = ThemedSpinnerAdapter(a)
                    if (pos > 0) v.setSelection(pos)
                }
            }
        }
        if (v is android.widget.CompoundButton) {
            // Галки и радиокнопки красятся акцентом темы. Цвет из ресурсов темы
            // framework запоминает и после смены темы может оставить прежний акцент,
            // поэтому ставим свой список цветов из палитры (выключенные — серые).
            tryTint {
                val tint = compoundTint()
                if (v.buttonTintList != tint) v.buttonTintList = tint
            }
        }
        if (v is android.widget.ProgressBar && v !is android.widget.SeekBar) {
            // Полоса хода красится акцентом темы поверх дорожки цвета рамки карточки.
            tryTint {
                val acc = android.content.res.ColorStateList.valueOf(palette().accent)
                if (v.progressTintList != acc) v.progressTintList = acc
                val track = android.content.res.ColorStateList.valueOf(palette().cardStroke)
                if (v.progressBackgroundTintList != track) v.progressBackgroundTintList = track
            }
        }
        if (v is android.widget.SeekBar) {
            // Ползунок красится акцентом темы, а не статическим цветом из разметки.
            tryTint {
                val acc = android.content.res.ColorStateList.valueOf(palette().accent)
                if (v.progressTintList != acc) v.progressTintList = acc
                if (v.thumbTintList != acc) v.thumbTintList = acc
            }
        }
        val shape = ThemeResources.shapeOf(v.background)
        if (shape != null && shape.contourColor != 0) applyContour(v, density)
        if (shape != null && shape.cardShadow) applyCardShadow(v, density)
        else if (shape != null && shape.itemShadow) applyItemShadow(v, density)
        if (allowed && v is android.widget.TextView) applyTextShadow(v, density)
        if (v is android.view.ViewGroup) {
            for (i in 0 until v.childCount) applyShadows(v.getChildAt(i), density, allowed)
        }
    }

    /** Фильтр «чёрно-белое»: полностью убирает цвет у значка. */
    fun monoFilter(): android.graphics.ColorFilter {
        val m = android.graphics.ColorMatrix()
        m.setSaturation(0f)
        return android.graphics.ColorMatrixColorFilter(m)
    }

    /** Цвет галок и радиокнопок: акцент темы, у выключенных — серый. */
    fun compoundTint(): android.content.res.ColorStateList {
        val p = palette()
        val states = arrayOf(
            intArrayOf(-android.R.attr.state_enabled),
            intArrayOf()
        )
        // В простом виде неактивная галка — приглушённым акцентом (в «Терминале» зеленоватым).
        val off = if (theme().plain != ThemeData.PLAIN_NONE) blend(p.accent, p.bg, 0.55f) else p.idle
        val colors = intArrayOf(off, p.accent)
        return android.content.res.ColorStateList(states, colors)
    }

    /** Фон всплывающего окна (AlertDialog) по теме — как фон карточек. */
    fun dialogBackground(density: Float): android.graphics.drawable.Drawable = cardShape(density)

    /** Фон выпадающего списка по теме — как фон карточек. */
    fun popupBackground(density: Float): android.graphics.drawable.Drawable = cardShape(density)

    private fun cardShape(density: Float): android.graphics.drawable.Drawable {
        val s = theme()
        val pal = palette()
        val radius = s.cardRadius * density
        val g = ThemeShape(cardShadow = false, itemShadow = false, oval = false, radiusPx = radius)
        g.shape = android.graphics.drawable.GradientDrawable.RECTANGLE
        g.cornerRadius = radius
        if (pal.cardGradient) {
            g.orientation = gradientOrientation(s.gradientAngle)
            g.colors = intArrayOf(pal.cardTop, pal.cardBottom)
        } else {
            g.setColor(pal.card)
        }
        if (s.cardStroke > 0) g.setStroke(Math.max(1, Math.round(s.cardStroke * density)), if (pal.cardGradient) pal.cardEdge else pal.cardStroke)
        return g
    }

    /** Адаптер выпадающего списка: пункты — наши разметки с цветами палитры (не платформенные, которые всегда чёрные в светлой основе). */
    fun spinnerAdapter(ctx: Context, items: List<String>): android.widget.ArrayAdapter<String> =
        ThemedSpinnerArrayAdapter(ctx, items)
}
