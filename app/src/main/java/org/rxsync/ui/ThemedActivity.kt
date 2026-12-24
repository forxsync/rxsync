package org.rxsync.ui

import android.content.res.Resources
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import org.rxsync.data.Diag

/**
 * Общий предок экранов Rxsync: подставляет цвета темы (через [ThemeResources])
 * и перерисовывает экран, когда параметры темы поменялись в настройках.
 */
open class ThemedActivity : AppCompatActivity() {

    private var shownSig: String? = null

    /** Фон окна из темы (цвет, полосы, шум). */
    protected var labBackground: ThemeBackgroundDrawable? = null
        private set

    /** Язык приложения: контекст с нужной локалью (для системных надписей вроде «Отмена» и «ОК»). */
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(Lang.wrap(newBase))
    }

    override fun getResources(): Resources = ThemeResources.wrap(super.getResources())

    override fun onCreate(savedInstanceState: Bundle?) {
        AppTheme.ensure(applicationContext)
        // Тема и язык могли смениться («Как в системе» — по настройке телефона) — пересчитываем.
        AppTheme.refresh(applicationContext)
        super.onCreate(savedInstanceState)
        applyBackground()
        shownSig = AppTheme.sig()
    }

    /** Ставит окну фон из текущей темы и красит системные поля. */
    protected fun applyBackground() {
        try {
            val bg = ThemeBackgroundDrawable.create(this, AppTheme.theme(), AppTheme.palette())
            labBackground = bg
            window.setBackgroundDrawable(bg)
        } catch (ignored: Exception) {
            // Фон окна по теме: не применился — остаётся стандартный.
        }
        applySystemBars()
    }

    /**
     * Системные поля (строка состояния сверху и полоса навигации снизу): цвет — фон темы,
     * а значки — контрастные ему: тёмные на светлом фоне и светлые на тёмном,
     * иначе системные надписи и значки не читаются.
     */
    private fun applySystemBars() {
        try {
            val pal = AppTheme.palette()
            window.statusBarColor = pal.bg
            window.navigationBarColor = pal.bg
            // Флаги SYSTEM_UI_FLAG_LIGHT_* устарели с API 30, но при targetSdk 28 ещё действуют;
            // при подъёме targetSdk выше 29 их надо заменить на WindowInsetsControllerCompat.
            val light = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            val decor = window.decorView
            val flags = decor.systemUiVisibility
            decor.systemUiVisibility = if (pal.dark) flags and light.inv() else flags or light
        } catch (ignored: Exception) {
            // Значки системных полей: не применились — остаются как были.
        }
    }

    /**
     * Система может сбросить значки системных полей (возврат из полноэкранного окна,
     * смена фокуса) — при получении фокуса ставим цвет и значки заново.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemBars()
    }

    override fun onContentChanged() {
        super.onContentChanged()
        applyShadowsToContent()
    }

    /** Тень текста из темы на все надписи экрана (кроме лицензии и руководства). */
    protected fun applyShadowsToContent() {
        val root = findViewById<android.view.View>(android.R.id.content) ?: return
        AppTheme.applyShadows(root, resources.displayMetrics.density, textShadowAllowed())
    }

    /** Нужна ли тень текста на этом экране (в «О приложении» → лицензия/руководство — нет). */
    protected open fun textShadowAllowed(): Boolean = true

    override fun onResume() {
        super.onResume()
        if (recreateOnLabChange() && shownSig != null && shownSig != AppTheme.sig()) {
            recreate()
        }
    }

    /** Нужно ли перерисовывать экран при смене параметров темы. */
    protected open fun recreateOnLabChange(): Boolean = true
}
