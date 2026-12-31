package org.rxsync.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Правила доступа к общей памяти: разрешение, корень общей памяти, верхняя папка обзора. */
class StorageRulesTest {

    @Test
    fun allFilesOnlyFromAndroid11() {
        assertFalse(StorageRules.needsAllFiles(26))
        assertFalse(StorageRules.needsAllFiles(29))
        assertTrue(StorageRules.needsAllFiles(30))
        assertTrue(StorageRules.needsAllFiles(36))
    }

    @Test
    fun publicRootFromOwnAppFolder() {
        assertEquals(
            "/storage/emulated/0",
            StorageRules.publicRoot("/storage/emulated/0/Android/data/org.rxsync.app/files")
        )
        assertEquals(
            "/storage/1234-5678",
            StorageRules.publicRoot("/storage/1234-5678/Android/data/org.rxsync.app/files")
        )
    }

    @Test
    fun publicRootEmptyForOtherPaths() {
        assertEquals("", StorageRules.publicRoot(null))
        assertEquals("", StorageRules.publicRoot("/data/user/0/org.rxsync.app/files"))
        // «/Android/data/» в самом начале пути — не корень общей памяти.
        assertEquals("", StorageRules.publicRoot("/Android/data/org.rxsync.app/files"))
        assertEquals("", StorageRules.publicRoot("/storage/emulated/0/Download"))
    }

    @Test
    fun topDirDependsOnAccess() {
        val root = "/storage/emulated/0"
        val own = "/storage/emulated/0/Android/data/org.rxsync.app/files"
        assertEquals(root, StorageRules.topDir(root, hasAccess = true, appDir = own))
        assertEquals(own, StorageRules.topDir(root, hasAccess = false, appDir = own))
        assertEquals(own, StorageRules.topDir("", hasAccess = true, appDir = own))
    }
}
