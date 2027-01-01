package org.home.library.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One catalogued book, mirroring the `book` table of `spec/schema.sql`.
 *
 * Rows are never hard-deleted: [deleted] marks a tombstone so the deletion can
 * sync. [dirty] is set while the row has local changes the sync server has not
 * acknowledged. [serverSeq] is the server's sequence number for the last
 * version received from it.
 */
@Entity(
    tableName = "book",
    indices = [Index("isbn13"), Index("title"), Index("location"), Index("dirty"), Index("server_seq")],
)
data class Book(
    @PrimaryKey val id: String,
    val title: String,
    val subtitle: String? = null,
    @ColumnInfo(defaultValue = "[]") val authors: List<String> = emptyList(),
    @ColumnInfo(defaultValue = "") val publisher: String = "",
    @ColumnInfo(name = "published_year") val publishedYear: Int? = null,
    val isbn13: String? = null,
    val isbn10: String? = null,
    val upc: String? = null,
    @ColumnInfo(name = "page_count") val pageCount: Int? = null,
    @ColumnInfo(name = "cover_url") val coverUrl: String? = null,
    val location: Location,
    @ColumnInfo(name = "location_detail") val locationDetail: String? = null,
    @ColumnInfo(name = "sub_location") val subLocation: String? = null,
    val notes: String? = null,
    @ColumnInfo(defaultValue = "manual") val source: BookSource = BookSource.MANUAL,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "updated_by") val updatedBy: String,
    @ColumnInfo(defaultValue = "0") val deleted: Boolean = false,
    @ColumnInfo(defaultValue = "0") val dirty: Boolean = false,
    @ColumnInfo(name = "server_seq", defaultValue = "0") val serverSeq: Long = 0,
) {
    /** Authors joined for display, e.g. "Cormen; Leiserson". */
    val authorsDisplay: String get() = authors.joinToString("; ")
}
