package com.jobhunter2.extraction

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.serializer

internal val STRING = buildJsonObject { put("type", "string") }

internal val NUMBER_OR_NULL =
    buildJsonObject {
        putJsonArray("type") {
            add("number")
            add("null")
        }
    }

internal inline fun <reified T : Enum<T>> enumSchema(): JsonObject {
    val values = serializer<T>().descriptor
    return buildJsonObject {
        put("type", "string")
        putJsonArray("enum") { repeat(values.elementsCount) { add(values.getElementName(it)) } }
    }
}

internal fun orNull(schema: JsonObject): JsonObject =
    buildJsonObject {
        putJsonArray("anyOf") {
            add(schema)
            add(buildJsonObject { put("type", "null") })
        }
    }

/** The API supports only 0 and 1 as [minItems]. */
internal fun listSchema(items: JsonObject, minItems: Int): JsonObject =
    buildJsonObject {
        put("type", "array")
        put("items", items)
        put("minItems", minItems)
    }

internal fun objectSchema(vararg properties: Pair<String, JsonElement>): JsonObject =
    buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { properties.forEach { (name, schema) -> put(name, schema) } }
        putJsonArray("required") { properties.forEach { (name) -> add(name) } }
        put("additionalProperties", false)
    }
