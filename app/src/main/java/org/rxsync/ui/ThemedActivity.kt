package org.rxsync.ui

import android.content.res.Resources
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Общий предок экранов Rxsync: подставляет цвета темы (через [ThemeResources])
 * и перерисовывает экран, когда параметры темы поменялись в настройках.
 */
open class ThemedActivity : AppCompatActivity() {

    private var shownSig: String? = null
    private var edgeReady = false

    /**
     * Корутинная область экрана: фоновые операции запускаются в ней и переходят
     * в главный поток через [withContext] или простой вызов после возврата.
     * Отменяется в [onDestroy], поэтому результат не придёт в закрытый экран.
     */
    val uiScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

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
    internal fun applyBackground() {
        try {
            val bg = ThemeBackgroundDrawable.create(this, AppTheme.theme(), AppTheme.palette())
            labBackground = bg
            window.setBackgroundDrawable(bg)
        } catch (ignored: Exception) {
            // Фон окна по теме: не применился — остаётся стандартный.
        }
        setupEdgeToEdge()
        applySystemBars()
    }

    /**
     * Содержимое экрана под системными полосами на всех версиях Android: окно рисуется
     * от края до края, под строкой состояния и полосой навигации виден фон темы
     * (windowBackground), а содержимое получает отступы по высоте этих полос и по вырезу
     * экрана. Клавиатурный отступ добавляется только на экранах с вводом — см.
     * [imeInsetEnabled].
     */
    private fun setupEdgeToEdge() {
        try {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            if (edgeReady) return
            val content = findViewById<View>(android.R.id.content) ?: return
            ViewCompat.setOnApplyWindowInsetsListener(content) { v, insets ->
                val bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
                val bottom = if (imeInsetEnabled()) {
                    maxOf(bars.bottom, insets.getInsets(WindowInsetsCompat.Type.ime()).bottom)
                } else {
                    bars.bottom
                }
                v.updatePadding(bars.left, bars.top, bars.right, bottom)
                WindowInsetsCompat.CONSUMED
            }
            edgeReady = true
            ViewCompat.requestApplyInsets(content)
        } catch (ignored: Exception) {
            // Отступы под системные поля: не применились — остаётся разметка как есть.
        }
    }

    /** Добавлять ли к отступу снизу высоту экранной клавиатуры (экраны с вводом). */
    protected open fun imeInsetEnabled(): Boolean = false

    /**
     * Системные полосы прозрачные (под ними — фон темы), значки контрастные ему:
     * тёмные на светлом фоне и светлые на тёмном, иначе системные надписи не читаются.
     */
    private fun applySystemBars() {
        try {
            val pal = AppTheme.palette()
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.TRANSPARENT
            // Android 10+: без полупрозрачной подложки под полосой навигации.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = !pal.dark
            controller.isAppearanceLightNavigationBars = !pal.dark
        } catch (ignored: Exception) {
            // Значки системных полос: не применились — остаются как были.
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
    internal fun applyShadowsToContent() {
        val root = findViewById<android.view.View>(android.R.id.content) ?: return
        ThemePaint.applyShadows(root, resources.displayMetrics.density, textShadowAllowed())
    }

    /** Нужна ли тень текста на этом экране (в «О приложении» → лицензия/руководство — нет). */
    protected open fun textShadowAllowed(): Boolean = true

    override fun onResume() {
        super.onResume()
        // Экран на переднем плане: в нём показываются окна подтверждения ключа и сертификата.
        PendingPrompts.onResumed(this)
        OpsDialogs.onResumed(this)
        if (recreateOnLabChange() && shownSig != null && shownSig != AppTheme.sig()) {
            recreate()
        }
    }

    override fun onPause() {
        PendingPrompts.onPaused(this)
        OpsDialogs.onPaused(this)
        super.onPause()
    }

    /** Нужно ли перерисовывать экран при смене параметров темы. */
    protected open fun recreateOnLabChange(): Boolean = true

    override fun onDestroy() {
        uiScope.cancel()
        super.onDestroy()
    }
}
