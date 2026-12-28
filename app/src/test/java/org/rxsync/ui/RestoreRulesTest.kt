package org.rxsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rxsync.data.Direction

/** Правила экрана восстановления: сторона архива, стартовая папка, кнопка и блокировки. */
class RestoreRulesTest {

    @Test
    fun archiveSideLocal_onlyToServerIsRemote() {
        assertFalse(RestoreRules.archiveSideLocal(Direction.TO_SERVER))
        assertTrue(RestoreRules.archiveSideLocal(Direction.FROM_SERVER))
        assertTrue(RestoreRules.archiveSideLocal(Direction.LOCAL))
        assertTrue(RestoreRules.archiveSideLocal("нечто"))
    }

    @Test
    fun sourceStartLocal() {
        // Назначение профиля на устройстве — начинаем с него.
        assertEquals("/storage/emulated/0/Backup",
            RestoreRules.sourceStartLocal(true, "  /storage/emulated/0/Backup  ", "/sdcard/Download"))
        // Назначение на сервере — обзор с общей папки.
        assertEquals("/sdcard/Download", RestoreRules.sourceStartLocal(false, "/backup", "/sdcard/Download"))
        // Пустое назначение — общая папка.
        assertEquals("/sdcard/Download", RestoreRules.sourceStartLocal(true, "  ", "/sdcard/Download"))
    }

    @Test
    fun sourceStartServer() {
        // Назначение на сервере — нормализованный путь.
        assertEquals("/backup/rxsync", RestoreRules.sourceStartServer(false, " backup//rxsync/ "))
        assertEquals("/", RestoreRules.sourceStartServer(false, "  "))
        // Назначение на устройстве — корень сервера.
        assertEquals("/", RestoreRules.sourceStartServer(true, "/backup"))
        // «..» поднимается, но не выше корня.
        assertEquals("/a", RestoreRules.sourceStartServer(false, "/a/b/.."))
        assertEquals("/", RestoreRules.sourceStartServer(false, "/.."))
    }

    @Test
    fun destReady_rules() {
        assertTrue(RestoreRules.destReady(destLocal = true, serverPath = null))
        assertTrue(RestoreRules.destReady(destLocal = true, serverPath = ""))
        assertFalse(RestoreRules.destReady(destLocal = false, serverPath = null))
        assertFalse(RestoreRules.destReady(destLocal = false, serverPath = "   "))
        assertTrue(RestoreRules.destReady(destLocal = false, serverPath = "/backup"))
    }

    @Test
    fun startEnabled_rules() {
        // Архив открыт, папка выбрана, работа не идёт — кнопка активна.
        assertTrue(RestoreRules.startEnabled(false, opened = true, keyPrompt = false, destReady = true))
        // Архив открыт, но папка на сервере не выбрана — нет.
        assertFalse(RestoreRules.startEnabled(false, opened = true, keyPrompt = false, destReady = false))
        // Архив закрыт паролем, показан блок пароля — кнопка активна (подскажет, что делать).
        assertTrue(RestoreRules.startEnabled(false, opened = false, keyPrompt = true, destReady = false))
        // Архив закрыт, блока пароля нет — нет.
        assertFalse(RestoreRules.startEnabled(false, opened = false, keyPrompt = false, destReady = true))
        // Идёт работа — всегда нет.
        assertFalse(RestoreRules.startEnabled(true, opened = true, keyPrompt = true, destReady = true))
    }

    @Test
    fun startBlock_order() {
        // Сначала «архив не открыт», даже если папка не выбрана.
        assertEquals(
            RestoreRules.Block.PASS_FIRST,
            RestoreRules.startBlock(opened = false, destLocal = false, serverPath = null, deviceDirSet = false)
        )
        assertEquals(
            RestoreRules.Block.SERVER_FOLDER,
            RestoreRules.startBlock(opened = true, destLocal = false, serverPath = "  ", deviceDirSet = true)
        )
        assertEquals(
            RestoreRules.Block.NO_DEVICE_DIR,
            RestoreRules.startBlock(opened = true, destLocal = true, serverPath = null, deviceDirSet = false)
        )
        assertEquals(
            RestoreRules.Block.NONE,
            RestoreRules.startBlock(opened = true, destLocal = true, serverPath = null, deviceDirSet = true)
        )
        assertEquals(
            RestoreRules.Block.NONE,
            RestoreRules.startBlock(opened = true, destLocal = false, serverPath = "/backup", deviceDirSet = false)
        )
    }

    @Test
    fun destLabel_device_and_server() {
        assertEquals(
            "/storage/emulated/0/Download/Rxsync",
            RestoreRules.destLabel(true, "/storage/emulated/0/Download/Rxsync", null, "Не выбрано", "Сервер:", "нет папки")
        )
        assertEquals("Не выбрано", RestoreRules.destLabel(true, null, null, "Не выбрано", "Сервер:", "нет папки"))
        assertEquals("Сервер: /backup", RestoreRules.destLabel(false, null, "/backup", "Не выбрано", "Сервер:", "нет папки"))
        assertEquals("Сервер: нет папки", RestoreRules.destLabel(false, null, "  ", "Не выбрано", "Сервер:", "нет папки"))
    }

    @Test
    fun spinFrames_cycle_and_out_of_range() {
        assertEquals(4, RestoreRules.SPIN_FRAMES.size)
        assertEquals("|", RestoreRules.spinMark(0))
        assertEquals("/", RestoreRules.spinMark(1))
        assertEquals("—", RestoreRules.spinMark(2))
        assertEquals("\\", RestoreRules.spinMark(3))
        // Кадр вне диапазона — первый знак.
        assertEquals("|", RestoreRules.spinMark(4))
        assertEquals("|", RestoreRules.spinMark(-1))
        // Цикл кадров.
        var f = 0
        val seen = ArrayList<Int>()
        repeat(6) {
            seen.add(f)
            f = RestoreRules.nextSpin(f, RestoreRules.SPIN_FRAMES.size)
        }
        assertEquals(listOf(0, 1, 2, 3, 0, 1), seen)
        assertEquals(0, RestoreRules.nextSpin(3, 0))
    }
}
