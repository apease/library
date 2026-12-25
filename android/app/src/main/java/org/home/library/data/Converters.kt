package org.home.library.data

import androidx.room.TypeConverter
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Room column converters. Unknown stored codes indicate a corrupt database. */
class Converters {
    private val authorsSerializer = ListSerializer(String.serializer())

    @TypeConverter
    fun authorsToJson(authors: List<String>): String = Json.encodeToString(authorsSerializer, authors)

    @TypeConverter
    fun authorsFromJson(json: String): List<String> = Json.decodeFromString(authorsSerializer, json)

    @TypeConverter
    fun locationToCode(location: Location): String = location.code

    @TypeConverter
    fun locationFromCode(code: String): Location =
        checkNotNull(Location.fromCode(code)) { "unknown location code in database: $code" }

    @TypeConverter
    fun sourceToCode(source: BookSource): String = source.code

    @TypeConverter
    fun sourceFromCode(code: String): BookSource =
        checkNotNull(BookSource.fromCode(code)) { "unknown source code in database: $code" }
}
