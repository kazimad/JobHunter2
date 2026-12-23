package com.jobhunter2.analysis

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.serializer

/** The name of an enum value in JSON, taken from its `@SerialName`. */
internal inline val <reified T : Enum<T>> T.wireName: String
    get() = Json.encodeToJsonElement(serializer<T>(), this).jsonPrimitive.content
