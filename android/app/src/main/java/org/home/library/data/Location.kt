package org.home.library.data

/** Where a book is kept. [code] is the value stored in the database and sent over sync. */
enum class Location(val code: String, val requiresDetail: Boolean) {
    HOME("home", false),
    WORK("work", false),
    RANCH("ranch", false),
    LOANED("loaned", true),
    OTHER("other", true);

    /** True when [detail] satisfies this location's free-text requirement. */
    fun isValidDetail(detail: String?): Boolean = !requiresDetail || !detail.isNullOrBlank()

    companion object {
        fun fromCode(code: String): Location? = entries.firstOrNull { it.code == code }
    }
}
