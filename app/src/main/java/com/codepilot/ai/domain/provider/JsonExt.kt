package com.codepilot.ai.domain.provider

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/** Shared tolerant JSON helpers for provider codecs. All are null-safe: malformed provider output must never crash the app. */
object ProviderJson {
    val lenient = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parseOrNull(text: String): JsonElement? =
        runCatching { lenient.parseToJsonElement(text) }.getOrNull()
}

fun JsonObject.str(name: String): String? =
    (this[name] as? JsonPrimitive)?.contentOrNull

fun JsonObject.int(name: String): Int? =
    (this[name] as? JsonPrimitive)?.intOrNull

/** Object at [name], or an empty object when absent/wrong-typed. */
fun JsonObject.obj(name: String): JsonObject =
    (this[name] as? JsonObject) ?: JsonObject(emptyMap())

fun JsonElement?.asObjectOrNull(): JsonObject? = this as? JsonObject

fun JsonObject.arrayOrEmpty(name: String): List<JsonElement> =
    (this[name] as? kotlinx.serialization.json.JsonArray) ?: emptyList()
