package org.home.library.data

/** Where a book is kept. [code] is the value stored in the database and sent over sync. */
enum class Location(val code: String, val requiresDetail: Boolean, val subLocations: List<String> = emptyList()) {
    HOME("home", false, listOf("bedroom", "office", "living_room", "dining_room")),
    WORK("work", false),
    RANCH("ranch", false),
    LOANED("loaned", true),
    OTHER("other", true);

    /** True when [detail] satisfies this location's free-text requirement. */
    fun isValidDetail(detail: String?): Boolean = !requiresDetail || !detail.isNullOrBlank()

    /** True when [sub] is null or a room of this location (sync-protocol 5.1). */
    fun isValidSubLocation(sub: String?): Boolean = sub == null || sub in subLocations

    companion object {
        fun fromCode(code: String): Location? = entries.firstOrNull { it.code == code }

        /** Display labels of room codes. */
        val SUB_LOCATION_LABELS = mapOf(
            "bedroom" to "Bedroom",
            "office" to "Office",
            "living_room" to "Living rm",
            "dining_room" to "Dining room",
        )

        /** A room code from loose text such as "Living rm" or "living room" (docs/exchange.md); null if unknown. */
        fun parseSubLocation(text: String): String? {
            var key = text.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }
            if (key.endsWith("rm")) key = key.dropLast(2) + "room"
            return SUB_LOCATION_LABELS.keys.firstOrNull { it.replace("_", "") == key }
        }
    }
}
