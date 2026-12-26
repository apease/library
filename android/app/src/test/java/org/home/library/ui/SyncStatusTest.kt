package org.home.library.ui

import org.home.library.ui.sync.syncStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncStatusTest {
    private val at = 1_766_700_000_000L

    @Test
    fun neverSynced() {
        assertEquals("Not synced yet", syncStatus(null, null, null, 0))
        assertEquals("Not synced yet. 1 change waiting to send", syncStatus(null, null, null, 1))
    }

    @Test
    fun nothingNewIsSaidPlainly() {
        val text = syncStatus(at, 0, 0, 0)
        assertTrue(text, text.startsWith("Last synced "))
        assertTrue(text, text.endsWith(": nothing new to send or receive"))
    }

    @Test
    fun countsArePluralisedAndZeroesOmitted() {
        assertTrue(syncStatus(at, 1, 0, 0).endsWith(": sent 1 change"))
        assertTrue(syncStatus(at, 0, 3, 0).endsWith(": received 3 changes"))
        assertTrue(syncStatus(at, 2, 1, 0).endsWith(": sent 2 changes, received 1 change"))
        assertTrue(syncStatus(at, 1, 0, 2).endsWith(": sent 1 change. 2 changes waiting to send"))
    }

    @Test
    fun olderSavedStateWithoutCounts() {
        val text = syncStatus(at, null, null, 0)
        assertTrue(text, text.startsWith("Last synced ") && !text.contains("sent") && !text.contains("nothing new"))
    }
}
