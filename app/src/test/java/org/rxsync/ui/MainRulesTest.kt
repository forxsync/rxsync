package org.rxsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rxsync.data.Access
import org.rxsync.data.Direction
import org.rxsync.ui.MainRules.EditCheck
import org.rxsync.ui.MainRules.Item
import org.rxsync.ui.MainRules.Menu
import org.rxsync.ui.MainRules.PickTitle
import org.rxsync.ui.MainRules.SwitchKind

/** Правила главного экрана: меню, правка порядка, обзор папок, отложенные действия. */
class MainRulesTest {

    @Test
    fun mainMenu_reorder_only_with_two_or_more() {
        assertEquals(listOf(Menu.SETTINGS, Menu.ABOUT), MainRules.mainMenu(0))
        assertEquals(listOf(Menu.SETTINGS, Menu.ABOUT), MainRules.mainMenu(1))
        assertEquals(listOf(Menu.REORDER, Menu.SETTINGS, Menu.ABOUT), MainRules.mainMenu(2))
    }

    @Test
    fun profileMenu_order_and_switches() {
        assertEquals(
            listOf(Item.CLONE, Item.RESTORE, Item.PREVIEW, Item.DEACTIVATE, Item.EMPTY_TRASH, Item.DELETE, Item.LOG),
            MainRules.profileMenu(cloneAllowed = true, hasRestore = true, active = true)
        )
        // У связанного профиля клонирования нет, архивов нет, профиль выключен.
        assertEquals(
            listOf(Item.PREVIEW, Item.ACTIVATE, Item.EMPTY_TRASH, Item.DELETE, Item.LOG),
            MainRules.profileMenu(cloneAllowed = false, hasRestore = false, active = false)
        )
        // Шифрованный профиль: предпросмотра нет.
        assertEquals(
            listOf(Item.ACTIVATE, Item.EMPTY_TRASH, Item.DELETE, Item.LOG),
            MainRules.profileMenu(cloneAllowed = false, hasRestore = false, active = false, canPreview = false)
        )
    }

    @Test
    fun hasTrash_server_only_with_file_ops() {
        assertFalse(MainRules.hasTrash(Direction.TO_SERVER, Access.RSYNC))
        assertTrue(MainRules.hasTrash(Direction.TO_SERVER, Access.SMB))
        assertTrue(MainRules.hasTrash(Direction.TO_SERVER, Access.FTPS))
        assertTrue(MainRules.hasTrash(Direction.LOCAL, Access.RSYNC))
    }

    @Test
    fun clearResult_reports_device_server_or_both() {
        assertEquals(MainRules.ClearResult.OK, MainRules.clearResult(deviceFail = false, serverFail = false))
        assertEquals(MainRules.ClearResult.DEVICE, MainRules.clearResult(deviceFail = true, serverFail = false))
        assertEquals(MainRules.ClearResult.SERVER, MainRules.clearResult(deviceFail = false, serverFail = true))
        assertEquals(MainRules.ClearResult.BOTH, MainRules.clearResult(deviceFail = true, serverFail = true))
    }

    @Test
    fun editCheck_wait_need_two_ok() {
        assertEquals(EditCheck.WAIT, MainRules.editCheck(batchActive = true, running = 0, count = 3))
        assertEquals(EditCheck.WAIT, MainRules.editCheck(batchActive = false, running = 1, count = 3))
        assertEquals(EditCheck.NEED_TWO, MainRules.editCheck(batchActive = false, running = 0, count = 1))
        assertEquals(EditCheck.OK, MainRules.editCheck(batchActive = false, running = 0, count = 2))
    }

    @Test
    fun folderStart_override_wins() {
        assertEquals(
            "/data",
            MainRules.folderStart(
                local = false, isSource = true, access = Access.FTPS,
                sources = listOf("/srv"), destination = "/backup",
                localStart = "/storage/emulated/0", startOverride = "/data"
            )
        )
    }

    @Test
    fun folderStart_source_takes_first_non_blank() {
        assertEquals(
            "/srv",
            MainRules.folderStart(
                local = false, isSource = true, access = Access.FTP,
                sources = listOf("", "  ", "/srv", "/srv2"), destination = "/backup",
                localStart = "/storage/emulated/0", startOverride = null
            )
        )
        // Источник пуст, сторона на сервере — корень сервера.
        assertEquals(
            "/",
            MainRules.folderStart(
                local = false, isSource = true, access = Access.FTP,
                sources = emptyList(), destination = "/backup",
                localStart = "/storage/emulated/0", startOverride = null
            )
        )
        // Для SFTP корень пустой: путь показывает сервер.
        assertEquals(
            "",
            MainRules.folderStart(
                local = false, isSource = true, access = Access.SFTP,
                sources = emptyList(), destination = "/backup",
                localStart = "/storage/emulated/0", startOverride = null
            )
        )
        // Источник на устройстве — стартовая папка устройства.
        assertEquals(
            "/storage/emulated/0",
            MainRules.folderStart(
                local = true, isSource = true, access = Access.SFTP,
                sources = emptyList(), destination = "/backup",
                localStart = "/storage/emulated/0", startOverride = null
            )
        )
    }

    @Test
    fun folderStart_destination_or_default() {
        assertEquals(
            "/backup",
            MainRules.folderStart(
                local = false, isSource = false, access = Access.SFTP,
                sources = listOf("/srv"), destination = "/backup",
                localStart = "/storage/emulated/0", startOverride = null
            )
        )
        assertEquals(
            "/",
            MainRules.folderStart(
                local = false, isSource = false, access = Access.FTP,
                sources = listOf("/srv"), destination = " ",
                localStart = "/storage/emulated/0", startOverride = null
            )
        )
        assertEquals(
            "/storage/emulated/0",
            MainRules.folderStart(
                local = true, isSource = false, access = Access.FTPS,
                sources = listOf("/srv"), destination = "",
                localStart = "/storage/emulated/0", startOverride = null
            )
        )
    }

    @Test
    fun pickTitle_by_side_and_access() {
        assertEquals(PickTitle.DEVICE, MainRules.pickTitle(true, Direction.TO_SERVER, Access.SFTP, true))
        assertEquals(PickTitle.DEVICE, MainRules.pickTitle(false, Direction.LOCAL, Access.FTP, false))
        assertEquals(PickTitle.RSYNC, MainRules.pickTitle(false, Direction.TO_SERVER, Access.RSYNC, true))
        assertEquals(PickTitle.DEVICE, MainRules.pickTitle(true, Direction.TO_SERVER, Access.RSYNC, true))
        assertEquals(PickTitle.SFTP, MainRules.pickTitle(false, Direction.TO_SERVER, Access.SFTP, true))
        assertEquals(PickTitle.SMB, MainRules.pickTitle(false, Direction.TO_SERVER, Access.SMB, true))
        assertEquals(PickTitle.FTPS, MainRules.pickTitle(false, Direction.TO_SERVER, Access.FTPS, true))
        assertEquals(PickTitle.FTP, MainRules.pickTitle(false, Direction.TO_SERVER, Access.FTP, false))
    }

    @Test
    fun switchKind_sides() {
        assertEquals(SwitchKind.OTHER_ITEM, MainRules.switchKind(Direction.LOCAL, otherLocal = true))
        assertEquals(SwitchKind.DEVICE, MainRules.switchKind(Direction.TO_SERVER, otherLocal = true))
        assertEquals(SwitchKind.SERVER, MainRules.switchKind(Direction.TO_SERVER, otherLocal = false))
        assertEquals(SwitchKind.SERVER, MainRules.switchKind(Direction.FROM_SERVER, otherLocal = false))
    }

    @Test
    fun otherPath_destination_or_source() {
        assertEquals("/backup", MainRules.otherPath(true, "/backup", listOf("/srv")))
        assertNull(MainRules.otherPath(true, "  ", listOf("/srv")))
        assertEquals("/srv", MainRules.otherPath(false, "/backup", listOf("", "/srv")))
        assertNull(MainRules.otherPath(false, "/backup", emptyList()))
    }

    @Test
    fun pending_priority_folder_start_batch_none() {
        assertEquals(
            MainRules.Pending.Folder("A", true),
            MainRules.pending("A" to true, "B", true)
        )
        assertEquals(MainRules.Pending.Start("B"), MainRules.pending(null, "B", true))
        assertEquals(MainRules.Pending.Batch, MainRules.pending(null, null, true))
        assertEquals(MainRules.Pending.None, MainRules.pending(null, null, false))
    }
}
