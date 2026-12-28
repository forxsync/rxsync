package org.rxsync.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Решение о запуске фоновой службы: отказ системы и повторы. */
class SyncStartTest {

    /** Класс с тем же именем, что у системного исключения Android 12+. */
    private class ForegroundServiceStartNotAllowedException : Exception("not allowed")

    @Test
    fun reasonOfBackgroundNotAllowed() {
        assertEquals(
            SyncStart.Reason.BACKGROUND_NOT_ALLOWED,
            SyncStart.reasonOf(ForegroundServiceStartNotAllowedException())
        )
    }

    @Test
    fun reasonOfFindsWrappedCause() {
        val wrapped = IllegalStateException("start", ForegroundServiceStartNotAllowedException())
        assertEquals(SyncStart.Reason.BACKGROUND_NOT_ALLOWED, SyncStart.reasonOf(wrapped))
    }

    @Test
    fun reasonOfOtherIsOther() {
        assertEquals(SyncStart.Reason.OTHER, SyncStart.reasonOf(SecurityException("denied")))
        assertEquals(SyncStart.Reason.OTHER, SyncStart.reasonOf(RuntimeException()))
    }

    @Test
    fun retryOnlyWhileAttemptsRemain() {
        assertTrue(SyncStart.shouldRetry(0))
        assertTrue(SyncStart.shouldRetry(1))
        assertTrue(SyncStart.shouldRetry(2))
        assertFalse(SyncStart.shouldRetry(3))
        assertFalse(SyncStart.shouldRetry(10))
        assertFalse(SyncStart.shouldRetry(-1))
    }

    @Test
    fun resultValuesAreDistinct() {
        assertEquals(4, SyncStart.Result.values().size)
        assertEquals(SyncStart.Result.STARTED, SyncStart.Result.valueOf("STARTED"))
    }
}
