package org.home.library.data

/**
 * Version order from sync-protocol 6.1: compare `updated_at`, then
 * `updated_by` as UTF-8 bytes. Positive when (aAt, aBy) is the newer version.
 */
fun compareVersions(aAt: Long, aBy: String, bAt: Long, bBy: String): Int {
    if (aAt != bAt) return aAt.compareTo(bAt)
    val a = aBy.encodeToByteArray()
    val b = bBy.encodeToByteArray()
    for (i in 0 until minOf(a.size, b.size)) {
        val c = a[i].toUByte().compareTo(b[i].toUByte())
        if (c != 0) return c
    }
    return a.size.compareTo(b.size)
}

/** Positive when this book is a newer version than [other] of the same record. */
fun Book.compareVersion(other: Book): Int = compareVersions(updatedAt, updatedBy, other.updatedAt, other.updatedBy)
