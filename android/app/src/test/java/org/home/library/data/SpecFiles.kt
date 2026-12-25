package org.home.library.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File

/** Access to the shared `spec/` directory; Gradle passes its path as `library.spec.dir`. */
object SpecFiles {
    val dir: File = File(checkNotNull(System.getProperty("library.spec.dir")) { "library.spec.dir not set" })

    fun text(path: String): String = File(dir, path).readText()

    fun vectors(name: String): JsonObject = Json.parseToJsonElement(text("test-vectors/$name.json")).jsonObject

    fun cases(name: String): List<JsonObject> = vectors(name)["cases"]!!.jsonArray.map { it.jsonObject }
}

internal fun JsonObject.obj(key: String): JsonObject = get(key)!!.jsonObject

internal fun JsonObject.arr(key: String): JsonArray = get(key)!!.jsonArray
