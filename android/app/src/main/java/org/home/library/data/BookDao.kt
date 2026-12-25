package org.home.library.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    /**
     * Live, title-ordered list of non-deleted books. [query] matches title,
     * subtitle, authors, publisher and ISBNs as a case-insensitive substring;
     * an empty [query] matches everything. A null [location] matches all.
     */
    @Query(
        """
        SELECT * FROM book
        WHERE deleted = 0
          AND (:location IS NULL OR location = :location)
          AND (:query = ''
               OR title LIKE '%' || :query || '%'
               OR subtitle LIKE '%' || :query || '%'
               OR authors LIKE '%' || :query || '%'
               OR publisher LIKE '%' || :query || '%'
               OR isbn13 LIKE '%' || :query || '%'
               OR isbn10 LIKE '%' || :query || '%')
        ORDER BY title COLLATE NOCASE, id
        """,
    )
    fun observe(query: String, location: Location?): Flow<List<Book>>

    @Query("SELECT * FROM book WHERE id = :id")
    suspend fun get(id: String): Book?

    @Query("SELECT * FROM book WHERE deleted = 0 AND (isbn13 = :isbn13 OR upc = :upc)")
    suspend fun findByIdentifier(isbn13: String?, upc: String?): List<Book>

    @Query("SELECT * FROM book WHERE dirty = 1")
    suspend fun dirty(): List<Book>

    @Query("SELECT * FROM book ORDER BY title COLLATE NOCASE, id")
    suspend fun all(): List<Book>

    @Upsert
    suspend fun upsert(book: Book)

    /** Clears `dirty` only if the row still holds the version that was sent (sync-protocol 6.3). */
    @Query("UPDATE book SET dirty = 0 WHERE id = :id AND updated_at = :updatedAt AND updated_by = :updatedBy")
    suspend fun markClean(id: String, updatedAt: Long, updatedBy: String): Int

    @Query("UPDATE book SET dirty = 1")
    suspend fun markAllDirty()

    @Query("SELECT COUNT(*) FROM book WHERE dirty = 1")
    fun observeDirtyCount(): Flow<Int>
}
