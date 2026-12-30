package org.rxsync.ui

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.rxsync.app.R

/**
 * Инструментальные тесты на устройстве: выбор языка приложения ([Lang.wrap]) и строки
 * для слоёв без экрана ([Str.get]) с настоящими ресурсами RU/EN/ZH. На JVM строки
 * пустые (контекста нет), поэтому проверка идёт только здесь.
 *
 * Тест меняет выбор языка в приложении; исходный выбор и локаль процесса
 * возвращаются в [tearDown].
 */
@RunWith(AndroidJUnit4::class)
class LangStrTest {

    private lateinit var app: Context
    private var savedLang = Lang.SYSTEM
    private lateinit var savedLocale: Locale

    @Before
    fun setUp() {
        app = InstrumentationRegistry.getInstrumentation().targetContext
        savedLang = Lang.selected(app)
        savedLocale = Locale.getDefault()
    }

    @After
    fun tearDown() {
        Lang.set(app, savedLang)
        Lang.wrap(app)
        Locale.setDefault(savedLocale)
    }

    /** Контекст, который отдаёт [Lang.wrap], берёт строки выбранного языка. */
    @Test
    fun wrapTakesSelectedLanguage() {
        Lang.set(app, Lang.RU)
        var c = Lang.wrap(app)
        assertEquals("Язык/language", c.getString(R.string.lang_row_label))
        assertEquals("Выбор языка", c.getString(R.string.settings_lang_title))
        assertEquals("Как в системе", c.getString(R.string.lang_item_system))

        Lang.set(app, Lang.EN)
        c = Lang.wrap(app)
        assertEquals("Language/language", c.getString(R.string.lang_row_label))
        assertEquals("Language", c.getString(R.string.settings_lang_title))
        assertEquals("As in system", c.getString(R.string.lang_item_system))

        Lang.set(app, Lang.ZH)
        c = Lang.wrap(app)
        assertEquals("语言/language", c.getString(R.string.lang_row_label))
        assertEquals("语言", c.getString(R.string.settings_lang_title))
        assertEquals("跟随系统", c.getString(R.string.lang_item_system))
    }

    /** [Lang.wrap] не меняет глобальную локаль процесса: она остаётся прежней. */
    @Test
    fun wrapKeepsDefaultLocale() {
        Lang.set(app, Lang.RU)
        val before = Locale.getDefault()
        Lang.wrap(app)
        assertEquals(before, Locale.getDefault())
    }

    /** [Lang.withLocale] строит контекст на заданном языке, не трогая глобальную локаль. */
    @Test
    fun withLocaleBuildsContextForCode() {
        val before = Locale.getDefault()
        assertEquals("Выбор языка", Lang.withLocale(app, Lang.RU).getString(R.string.settings_lang_title))
        assertEquals("Language", Lang.withLocale(app, Lang.EN).getString(R.string.settings_lang_title))
        assertEquals("语言", Lang.withLocale(app, Lang.ZH).getString(R.string.settings_lang_title))
        assertEquals(before, Locale.getDefault())
    }

    /** [Str.get] отдаёт строку на действующем языке и подставляет аргументы. */
    @Test
    fun strUsesActiveLanguageAndFormatsArguments() {
        Lang.set(app, Lang.RU)
        Lang.wrap(app)
        assertEquals("Выбор языка", Str.get(R.string.settings_lang_title))
        assertEquals("каждый день в 08:00", Str.get(R.string.sched_row_daily, "08:00"))

        Lang.set(app, Lang.EN)
        Lang.wrap(app)
        assertEquals("Language", Str.get(R.string.settings_lang_title))
        assertEquals("every day at 08:00", Str.get(R.string.sched_row_daily, "08:00"))
        assertEquals(
            "on Monday at 10:30",
            Str.get(R.string.sched_row_weekly, "Monday", "10:30")
        )

        Lang.set(app, Lang.ZH)
        Lang.wrap(app)
        assertEquals("语言", Str.get(R.string.settings_lang_title))
        assertEquals("每天 08:00", Str.get(R.string.sched_row_daily, "08:00"))
    }

    /** «Как в системе»: действующий язык — язык телефона (неизвестный — английский). */
    @Test
    fun systemChoiceUsesPhoneLanguage() {
        Lang.set(app, Lang.SYSTEM)
        Lang.wrap(app)
        val code = LangPick.fromSystemTag(Lang.systemLang(app))
        assertTrue(code == Lang.RU || code == Lang.EN || code == Lang.ZH)
        assertEquals(code, Lang.active(app))
        val expected = when (code) {
            Lang.RU -> "Выбор языка"
            Lang.ZH -> "语言"
            else -> "Language"
        }
        assertEquals(expected, Str.get(R.string.settings_lang_title))
    }
}
