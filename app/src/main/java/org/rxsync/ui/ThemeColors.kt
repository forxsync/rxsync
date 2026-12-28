package org.rxsync.ui

import kotlin.math.roundToInt
import org.rxsync.data.ThemeData
import org.rxsync.data.ThemeTint

/**
 * Расчёт цветов по теме приложения: преобразования цветов, палитра, окантовка меток,
 * направление градиента, цвет тени объекта. Действующая тема и палитра — в [AppTheme].
 */
object ThemeColors {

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

    /**
     * Цвет тени по цвету объекта: на светлом фоне — темнее, на тёмном — светлее.
     * Оттенок остаётся тем же, меняется только светлота.
     */
    fun shadowOf(objectColor: Int, onDark: Boolean): Int {
        val c = (objectColor and 0x00FFFFFF) or 0xFF000000.toInt()
        return if (onDark) blend(c, 0xFFFFFFFF.toInt(), 0.22f)
        else blend(c, 0xFF000000.toInt(), 0.30f)
    }
}
