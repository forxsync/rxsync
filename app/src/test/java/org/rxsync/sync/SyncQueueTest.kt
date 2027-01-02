package org.rxsync.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Очередь фоновой службы: запуск работника, порядок профилей, остановка службы. */
class SyncQueueTest {

    @Test
    fun startOnEmptyRunsWorker() {
        val q = SyncQueue()
        assertTrue(q.start(listOf("a"), 5))
        assertTrue(q.working)
        assertEquals(5, q.lastStartId)
        assertEquals("a", q.poll())
        assertNull(q.poll())
        // Очередь пуста — служба останавливается с номером последнего запуска.
        assertEquals(5, q.finishIfEmpty())
        assertFalse(q.working)
    }

    @Test
    fun startWithoutIdsDoesNothing() {
        val q = SyncQueue()
        assertFalse(q.start(emptyList(), 7))
        assertFalse(q.working)
        assertTrue(q.isEmpty())
        assertEquals(7, q.finishIfEmpty())
    }

    @Test
    fun idsDuringWorkAreQueued() {
        val q = SyncQueue()
        assertTrue(q.start(listOf("a"), 1))
        assertFalse(q.start(listOf("b", "c"), 2))
        assertTrue(q.working)
        assertEquals("a", q.poll())
        assertEquals("b", q.poll())
        assertEquals("c", q.poll())
        // Новый запуск во время работы: остановка идёт с его номером.
        assertEquals(2, q.finishIfEmpty())
    }

    @Test
    fun profileAddedWhileStoppingIsNotLost() {
        val q = SyncQueue()
        assertTrue(q.start(listOf("a"), 1))
        assertEquals("a", q.poll())
        // Работник собрался останавливаться, но пришёл новый запуск с профилем.
        q.start(listOf("b"), 2)
        assertNull(q.finishIfEmpty())
        assertEquals("b", q.poll())
        assertEquals(2, q.finishIfEmpty())
    }

    @Test
    fun newStartAfterStopRunsWorkerAgain() {
        val q = SyncQueue()
        assertTrue(q.start(listOf("a"), 1))
        q.poll()
        q.finishIfEmpty()
        assertFalse(q.working)
        assertTrue(q.start(listOf("b"), 2))
        assertTrue(q.working)
    }

    @Test
    fun clearWorkingAllowsRestart() {
        val q = SyncQueue()
        // Фоновая служба не смогла уйти в фон: работа не началась, отметка снята.
        assertTrue(q.start(listOf("a"), 1))
        q.clearWorking()
        assertFalse(q.working)
        // Профиль остался в очереди — следующий запуск снова поднимает работника.
        assertTrue(q.start(emptyList(), 2))
    }

    @Test
    fun addFollowerAtEnd() {
        val q = SyncQueue()
        q.start(listOf("leader"), 1)
        q.add("follower")
        assertEquals("leader", q.poll())
        assertEquals("follower", q.poll())
        assertEquals(1, q.finishIfEmpty())
    }

    @Test
    fun externalFlagIsKeptPerProfile() {
        val q = SyncQueue()
        q.start(listOf("a"), 1, external = true)
        q.start(listOf("b"), 2)
        assertEquals("a", q.poll())
        assertTrue(q.takeExternal("a"))
        assertEquals("b", q.poll())
        assertFalse(q.takeExternal("b"))
        // Признак снимается при первом обращении.
        assertFalse(q.takeExternal("a"))
    }

    @Test
    fun clearEmptiesQueue() {
        val q = SyncQueue()
        q.start(listOf("a", "b"), 1)
        q.clear()
        assertTrue(q.isEmpty())
        assertNull(q.poll())
        // Работник завершает работу и останавливает службу.
        assertEquals(1, q.finishIfEmpty())
        assertFalse(q.working)
    }
}
