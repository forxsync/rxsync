package org.rxsync.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rxsync.ui.Lang

/** Памятка «КАК РАСШИФРОВАТЬ…» в корне архива: имя архива, ссылка на скрипт, язык. */
class ArchiveNoteTest {

    @Test
    fun russianTextContainsArchiveNameAndScript() {
        val t = ArchiveNote.text("Backup_2026-12-27", Lang.RU)
        assertTrue(t.startsWith("КАК РАСШИФРОВАТЬ АРХИВ RXSYNC\n"))
        assertTrue(t.contains("Backup_2026-12-27"))
        assertTrue(t.contains("rxsync-decrypt.py"))
    }

    @Test
    fun englishTextStartsWithEnglishHeader() {
        val t = ArchiveNote.text("Backup_2026-12-27", Lang.EN)
        assertTrue(t.startsWith("HOW TO DECRYPT AN RXSYNC ARCHIVE\n"))
        assertTrue(t.contains("Backup_2026-12-27"))
        assertTrue(t.contains("rxsync-decrypt.py"))
    }

    @Test
    fun chineseTextStartsWithChineseHeader() {
        val t = ArchiveNote.text("Backup_2026-12-27", Lang.ZH)
        assertTrue(t.startsWith("如何解密 RXSYNC 归档\n"))
        assertTrue(t.contains("Backup_2026-12-27"))
        assertTrue(t.contains("rxsync-decrypt.py"))
    }

    @Test
    fun unknownLangFallsBackToRussian() {
        assertEquals(ArchiveNote.text("A", Lang.RU), ArchiveNote.text("A", "xx"))
        assertEquals(ArchiveNote.text("A", Lang.RU), ArchiveNote.text("A", ""))
    }
}
