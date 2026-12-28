package com.violakrd.workspace.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.booleanOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** One reader for every answer. Fields the app does not know are skipped, so the server can grow first. */
public val WorkspaceJson: Json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
}

/** The workspace runs on Erbil time, whatever the phone is set to. */
public val WorkspaceZone: ZoneId = ZoneId.of("Asia/Baghdad")

/** PHP writes an empty map as `[]`. This reads both forms. */
public open class PhpMapSerializer<V>(values: KSerializer<V>) :
    JsonTransformingSerializer<Map<String, V>>(MapSerializer(String.serializer(), values)) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        if (element is JsonArray && element.isEmpty()) JsonObject(emptyMap()) else element
}

/** A yes or no that comes straight from the database, where it is a 1 or a 0. */
internal object LooseBoolean : JsonTransformingSerializer<Boolean>(Boolean.serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        if (element is JsonPrimitive && element.booleanOrNull == null) JsonPrimitive(element.content == "1") else element
}

/**
 * A day as the server writes it. The calendar sends `2026-12-28`; Home sends the same day as the moment it
 * starts in Erbil, written in UTC (`2026-12-27T21:00:00.000000Z`). Cutting the text would give the wrong day.
 */
public fun parseWorkspaceDay(value: String?): LocalDate? {
    if (value.isNullOrBlank()) return null
    return try {
        when {
            value.length == 10 -> LocalDate.parse(value)
            'T' in value && (value.endsWith("Z") || value.lastIndexOf('+') > 10) ->
                OffsetDateTime.parse(value).atZoneSameInstant(WorkspaceZone).toLocalDate()
            else -> parseWorkspaceTime(value)?.atZone(WorkspaceZone)?.toLocalDate()
        }
    } catch (_: DateTimeParseException) {
        null
    }
}

private val plainTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm[:ss]")

/** A moment. Times without a zone, such as `2026-12-28 15:00:00`, are Erbil times. */
public fun parseWorkspaceTime(value: String?): Instant? {
    if (value.isNullOrBlank()) return null
    return try {
        when {
            value.length == 10 -> LocalDate.parse(value).atStartOfDay(WorkspaceZone).toInstant()
            'T' in value && (value.endsWith("Z") || value.lastIndexOf('+') > 10) -> OffsetDateTime.parse(value).toInstant()
            'T' in value -> LocalDateTime.parse(value).atZone(WorkspaceZone).toInstant()
            else -> LocalDateTime.parse(value, plainTime).atZone(WorkspaceZone).toInstant()
        }
    } catch (_: DateTimeParseException) {
        null
    }
}
