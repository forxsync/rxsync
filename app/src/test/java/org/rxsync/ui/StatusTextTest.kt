package org.rxsync.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Строки статуса восстановления: первая строка с ходом, вторая — имя файла. */
class StatusTextTest {

    @Test
    fun head_without_progressText() {
        assertEquals("⏳  42%", StatusText.head("⏳", 42, ""))
    }

    @Test
    fun head_with_progressText() {
        assertEquals("⏳  42% · Файл 3 из 10", StatusText.head("⏳", 42, "Файл 3 из 10"))
    }

    @Test
    fun full_without_name_is_head_only() {
        assertEquals("⏳  42%", StatusText.full("⏳  42%", "", "file.txt"))
    }

    @Test
    fun full_with_name_adds_second_line() {
        assertEquals("⏳  42%\nfile.txt", StatusText.full("⏳  42%", "file.txt", "file.txt"))
        assertEquals("⏳  42%\nfile…", StatusText.full("⏳  42%", "file.txt", "file…"))
    }
}
