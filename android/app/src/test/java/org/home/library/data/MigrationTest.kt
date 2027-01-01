package org.home.library.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Libraries made by older versions of the app open with their books intact. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), LibraryDatabase::class.java)

    @Test
    fun version1To2AddsSubLocationAndKeepsRows() {
        helper.createDatabase("migration-test", 1).use { db ->
            db.execSQL(
                "INSERT INTO book (id, title, authors, publisher, location, source, created_at, updated_at, updated_by, deleted, dirty, server_seq) " +
                    "VALUES ('00000000-0000-4000-8000-000000000001', 'Burning Chrome', '[]', '', 'home', 'manual', 1, 2, 'phone', 0, 1, 0)",
            )
        }
        helper.runMigrationsAndValidate("migration-test", 2, true, LibraryDatabase.MIGRATION_1_2).use { db ->
            db.query("SELECT title, location, sub_location, dirty FROM book").use { c ->
                c.moveToFirst()
                assertEquals("Burning Chrome", c.getString(0))
                assertEquals("home", c.getString(1))
                assertEquals(true, c.isNull(2))
                assertEquals(1, c.getInt(3))
            }
        }
    }
}
