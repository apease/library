package org.home.library.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The Room table must have exactly the columns of `book` in `spec/schema.sql`. */
@RunWith(RobolectricTestRunner::class)
class SchemaParityTest {
    @Test
    fun roomColumnsMatchSharedSchema() {
        val sql = SpecFiles.text("schema.sql")
        val bookTable = sql.substringAfter("CREATE TABLE IF NOT EXISTS book (").substringBefore("\n);")
        val specColumns = Regex("""^\s{4}(\w+)\s+(TEXT|INTEGER)\b""", RegexOption.MULTILINE)
            .findAll(bookTable).map { it.groupValues[1] }.toSet()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).allowMainThreadQueries().build()
        val roomColumns = mutableSetOf<String>()
        db.openHelper.readableDatabase.query("PRAGMA table_info(book)").use { c ->
            while (c.moveToNext()) roomColumns += c.getString(c.getColumnIndexOrThrow("name"))
        }
        db.close()
        assertEquals(specColumns, roomColumns)
    }
}
