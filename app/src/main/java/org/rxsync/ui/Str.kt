package org.rxsync.ui

import android.annotation.SuppressLint
import android.content.Context
import androidx.annotation.StringRes

/**
 * Строки для слоёв без экрана (хранилище, сеть, фоновые задачи): берутся из ресурсов
 * на действующем языке приложения. Контекст запоминается при запуске приложения
 * ([org.rxsync.app.App]) и при показе экранов ([Lang.wrap]); пока его нет (например,
 * в тестах), строки пустые.
 */
// Держим applicationContext: он живёт столько же, сколько процесс, утечки нет.
@SuppressLint("StaticFieldLeak")
object Str {

    @Volatile
    private var appCtx: Context? = null

    /** Контекст с локалью действующего языка: строится один раз на язык. */
    @Volatile
    private var localized: Context? = null
    @Volatile
    private var localizedCode: String? = null

    fun remember(ctx: Context) {
        val app = ctx.applicationContext ?: ctx
        if (app !== appCtx) {
            appCtx = app
            localized = null
            localizedCode = null
        }
    }

    fun get(@StringRes id: Int, vararg args: Any): String {
        val c = context() ?: return ""
        return c.getString(id, *args)
    }

    private fun context(): Context? {
        val c = appCtx ?: return null
        val code = Lang.active(c)
        val cached = localized
        if (cached != null && localizedCode == code) return cached
        val nc = Lang.withLocale(c, code)
        localized = nc
        localizedCode = code
        return nc
    }
}
