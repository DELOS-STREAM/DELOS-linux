package com.limelight.xbox

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive

/** A JSON object of [fields]: text, numbers, booleans, elements and lists of these. */
internal fun json(vararg fields: Pair<String, Any>): JsonObject = JsonObject().apply { fields.forEach { (key, value) -> add(key, element(value)) } }

private fun element(value: Any): JsonElement = when (value) {
    is JsonElement -> value
    is String -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    is List<*> -> JsonArray().apply { value.forEach { add(element(it!!)) } }
    else -> throw IllegalArgumentException(value.javaClass.name)
}

/** [text] as a JSON object; null when it is something else. */
internal fun parseObject(text: String): JsonObject? = runCatching { JsonParser.parseString(text) as? JsonObject }.getOrNull()

/** The text (or number, as text) under [key]; null when it is missing, null or a structure. */
internal fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.asString

internal fun JsonObject.long(key: String): Long? = text(key)?.toDoubleOrNull()?.toLong()

internal fun JsonObject.flag(key: String): Boolean = (get(key) as? JsonPrimitive)?.let { it.isBoolean && it.asBoolean } == true

internal fun JsonObject.child(key: String): JsonObject? = get(key) as? JsonObject

/** The objects in the array under [key]; none when there is no array. */
internal fun JsonObject.children(key: String): List<JsonObject> = (get(key) as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
