package org.home.library.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsRepositoryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun TestScope.repo(fileName: String = "settings.preferences_pb") = SettingsRepository(
        PreferenceDataStoreFactory.create(scope = backgroundScope) { tmp.root.resolve(fileName) },
    )

    @Test
    fun defaultsToHome() = runTest(UnconfinedTestDispatcher()) {
        assertEquals(LibrarySettings(), repo().settings.first())
    }

    @Test
    fun defaultLocationPersistsAndRequiresDetail() = runTest(UnconfinedTestDispatcher()) {
        val settings = repo()
        assertTrue(settings.setDefaultLocation(Location.RANCH, "by the barn"))
        assertEquals(Location.RANCH, settings.settings.first().defaultLocation)
        assertFalse(settings.setDefaultLocation(Location.OTHER, " "))
        assertEquals(Location.RANCH, settings.settings.first().defaultLocation)
        assertTrue(settings.setDefaultLocation(Location.OTHER, " Storage unit "))
        assertEquals(LibrarySettings(Location.OTHER, "Storage unit"), settings.settings.first())
        assertTrue(settings.setDefaultLocation(Location.WORK, null))
        assertEquals(LibrarySettings(Location.WORK, null), settings.settings.first())
    }

    @Test
    fun defaultRoomIsKeptOnlyWhereItBelongs() = runTest(UnconfinedTestDispatcher()) {
        val settings = repo()
        assertTrue(settings.setDefaultLocation(Location.HOME, null, "bedroom"))
        assertEquals("bedroom", settings.settings.first().defaultSubLocation)
        assertFalse(settings.setDefaultLocation(Location.WORK, null, "bedroom"))
        assertEquals(Location.HOME, settings.settings.first().defaultLocation)
        assertTrue(settings.setDefaultLocation(Location.LOANED, "Alice", null))
        assertEquals(LibrarySettings(Location.LOANED, "Alice"), settings.settings.first())
        assertTrue(settings.setDefaultLocation(Location.HOME, "stale", "office"))
        assertEquals(LibrarySettings(Location.HOME, null, defaultSubLocation = "office"), settings.settings.first())
    }

    @Test
    fun deviceIdIsStable() = runTest(UnconfinedTestDispatcher()) {
        val settings = repo()
        val id = settings.deviceId()
        assertEquals(36, id.length)
        assertEquals(id, settings.deviceId())
    }

    @Test
    fun apiKeyBlankClears() = runTest(UnconfinedTestDispatcher()) {
        val settings = repo()
        settings.setGoogleBooksApiKey(" abc ")
        assertEquals("abc", settings.settings.first().googleBooksApiKey)
        settings.setGoogleBooksApiKey("")
        assertEquals(null, settings.settings.first().googleBooksApiKey)
    }
}
