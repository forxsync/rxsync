package org.rxsync.ui

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** Выбор языка приложения: выбранный язык главнее языка телефона, «как в системе» — по языку телефона. */
class LangPickTest {

    @Test
    fun fromSystemTag_ru() {
        assertEquals(Lang.RU, LangPick.fromSystemTag("ru"))
        assertEquals(Lang.RU, LangPick.fromSystemTag("ru-RU"))
    }

    @Test
    fun fromSystemTag_zh() {
        assertEquals(Lang.ZH, LangPick.fromSystemTag("zh"))
        assertEquals(Lang.ZH, LangPick.fromSystemTag("zh-CN"))
        assertEquals(Lang.ZH, LangPick.fromSystemTag("zh-TW"))
    }

    @Test
    fun fromSystemTag_en_and_unknown() {
        assertEquals(Lang.EN, LangPick.fromSystemTag("en-US"))
        assertEquals(Lang.EN, LangPick.fromSystemTag("de-DE"))
        assertEquals(Lang.EN, LangPick.fromSystemTag(""))
    }

    @Test
    fun active_selected_wins() {
        assertEquals(Lang.RU, LangPick.active(Lang.RU, "en-US"))
        assertEquals(Lang.ZH, LangPick.active(Lang.ZH, "ru-RU"))
        assertEquals(Lang.EN, LangPick.active(Lang.EN, "zh-CN"))
    }

    @Test
    fun active_system_follows_phone() {
        assertEquals(Lang.RU, LangPick.active(Lang.SYSTEM, "ru-RU"))
        assertEquals(Lang.ZH, LangPick.active(Lang.SYSTEM, "zh-CN"))
        assertEquals(Lang.EN, LangPick.active(Lang.SYSTEM, "en-US"))
        // Неизвестный код выбора равносилен «Как в системе».
        assertEquals(Lang.EN, LangPick.active("", "en-US"))
        assertEquals(Lang.ZH, LangPick.active("de", "zh-CN"))
    }

    @Test
    fun localeOf_distinct_for_each_language() {
        assertEquals(Locale.forLanguageTag("ru"), LangPick.localeOf(Lang.RU))
        assertEquals(Locale.SIMPLIFIED_CHINESE, LangPick.localeOf(Lang.ZH))
        assertEquals(Locale.ENGLISH, LangPick.localeOf(Lang.EN))
        assertNotEquals(LangPick.localeOf(Lang.RU), LangPick.localeOf(Lang.EN))
        assertNotEquals(LangPick.localeOf(Lang.ZH), LangPick.localeOf(Lang.EN))
    }
}
