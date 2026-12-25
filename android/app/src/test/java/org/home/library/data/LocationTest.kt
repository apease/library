package org.home.library.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationTest {
    @Test
    fun codesRoundTrip() {
        Location.entries.forEach { assertEquals(it, Location.fromCode(it.code)) }
        assertNull(Location.fromCode("garage"))
    }

    @Test
    fun loanedAndOtherRequireDetail() {
        assertFalse(Location.LOANED.isValidDetail(null))
        assertFalse(Location.OTHER.isValidDetail("  "))
        assertTrue(Location.LOANED.isValidDetail("Alice"))
        assertTrue(Location.HOME.isValidDetail(null))
    }
}
