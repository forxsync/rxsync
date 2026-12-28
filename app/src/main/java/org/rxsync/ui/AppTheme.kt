package org.rxsync.ui

import android.content.Context
import org.rxsync.app.R
import org.rxsync.data.ThemeData
import org.rxsync.data.ThemeOverride
import androidx.core.content.edit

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

    // ---------- тема приложения: как в системе / светлая / тёмная, готовая тема, поправки ----------

    const val MODE_SYSTEM = "system"
    const val MODE_LIGHT = "light"
    const val MODE_DARK = "dark"

    /** Первичная загрузка темы при открытии экрана. */
    fun ensure(ctx: Context) {
        refresh(ctx)
    }

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("rxsync_lab", Context.MODE_PRIVATE)

    /** Кнопка «Как в системе» / «Светлая» / «Тёмная». */
    fun mode(ctx: Context): String {
        val m = prefs(ctx).getString("theme_mode", MODE_SYSTEM) ?: MODE_SYSTEM
        return if (m == MODE_LIGHT || m == MODE_DARK) m else MODE_SYSTEM
    }

    fun setMode(ctx: Context, m: String) {
        prefs(ctx).edit { putString("theme_mode", m) }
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
        prefs(ctx).edit { putInt(k, choice.coerceIn(0, ThemeData.CHOICE_COUNT - 1)) }
        refresh(ctx)
    }

    /**
     * Галка «Простой вид» в «Настройках» → «Внешний вид»: утилитарное оформление
     * без украшений (по умолчанию выключена).
     */
    fun simpleOn(ctx: Context): Boolean = prefs(ctx).getBoolean("simple_on", false)

    fun setSimpleOn(ctx: Context, on: Boolean) {
        prefs(ctx).edit { putBoolean("simple_on", on) }
        refresh(ctx)
    }

    /** Галка «Терминал» в простом виде: чёрный экран и зелёный текст, как в консоли (по умолчанию выключена). */
    fun simpleTerm(ctx: Context): Boolean = prefs(ctx).getBoolean("simple_term", false)

    fun setSimpleTerm(ctx: Context, on: Boolean) {
        prefs(ctx).edit { putBoolean("simple_term", on) }
        refresh(ctx)
    }

    /** Поправки экрана «Внешний вид» для стороны темы (светлая / тёмная). */
    fun overrideFor(ctx: Context, kind: String): ThemeOverride {
        val k = if (kind == ThemeData.KIND_DARK) "ovr_dark" else "ovr_light"
        return ThemeOverride.fromJson(prefs(ctx).getString(k, "") ?: "")
    }

    fun setOverride(ctx: Context, kind: String, o: ThemeOverride?) {
        val k = if (kind == ThemeData.KIND_DARK) "ovr_dark" else "ovr_light"
        prefs(ctx).edit { putString(k, if (o == null || o.isEmpty()) "" else o.toJson().toString()) }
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

    fun palette(): Palette {
        val t = theme()
        if (palTheme == t) palCache?.let { return it }
        val p = ThemeColors.paletteFor(t)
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
            val l = ThemeColors.luma(raw)
            return ThemeColors.opaque(l, l, l)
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

    /** Адаптер выпадающего списка: пункты — наши разметки с цветами палитры (не платформенные, которые всегда чёрные в светлой основе). */
    fun spinnerAdapter(ctx: Context, items: List<String>): android.widget.ArrayAdapter<String> =
        ThemedSpinnerArrayAdapter(ctx, items)
}
