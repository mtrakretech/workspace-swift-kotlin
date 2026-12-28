package com.violakrd.workspace.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable
public enum class AttendanceState {
    @SerialName("ready") Ready,
    @SerialName("unlinked") Unlinked,
    @SerialName("missing") Missing,
}

/** `GET /workspace/attendance/today`: the person's own day at the fingerprint clock. */
@Serializable
public data class Attendance(
    val state: AttendanceState,
    val date: String = "",
    val arrival: String? = null,
    val departure: String? = null,
    val seconds: Int = 0,
    /** Still at work: the total goes on growing between two answers. */
    val estimated: Boolean = false,
)

/** The attendance card is in Sorani for everyone, so its words live here and not in the translations. */
public object AttendanceWords {
    public const val shift: String = "کاتی دەوام"
    public const val arrival: String = "هاتن"
    public const val departure: String = "ڕۆیشتن"
    public const val from: String = "10 بەیانی"
    public const val until: String = "6 ئێوارە"
    public const val unavailable: String = "کاتی دەوام بەردەست نییە"
    private const val notRecorded = "تۆمار نەکراوە"
    private val weekdays = listOf("دووشەممە", "سێشەممە", "چوارشەممە", "پێنجشەممە", "هەینی", "شەممە", "یەکشەممە")

    public fun headline(attendance: Attendance?): String = when (attendance?.state) {
        null -> "کاتی دەوام بار دەکرێت…"
        AttendanceState.Unlinked -> "داوا لە بەڕێوەبەر بکە هەژمارەکەت بپەیوەستێنێت"
        AttendanceState.Missing -> "هەژماری دەوامەکەت نەدۆزرایەوە"
        AttendanceState.Ready -> when (val at = attendance.arrival?.clock()) {
            null -> "هێشتا هاتنت تۆمار نەکراوە"
            else -> when {
                at <= "10:00" -> "لە کاتی خۆیدا هاتیت، دەست خۆش!"
                at < "10:11" -> "کەمێک دواکەوتیت، بەهێز دەست پێ بکە!"
                else -> "دواکەوتیت، سبەی زووتر وەرە!"
            }
        }
    }

    public fun time(timestamp: String?): String {
        val clock = timestamp?.clock() ?: return notRecorded
        val hour = clock.take(2).toInt()
        return "${(hour % 12).let { if (it == 0) 12 else it }}:${clock.takeLast(2)} ${if (hour < 12) "بەیانی" else "ئێوارە"}"
    }

    public fun day(date: LocalDate): String = "${weekdays[date.dayOfWeek.value - 1]} ${date.dayOfMonth}/${date.monthValue}"

    /** The clock's own time of day. It is already Erbil time and is never moved to the phone's zone. */
    private fun String.clock(): String? = takeIf { length >= 16 }?.substring(11, 16)
}

public enum class City { Erbil, Duhok, Akre }

@Serializable
public data class CurrentWeather(
    val temperature: Double,
    val conditionCode: String,
    val daylight: Boolean = true,
)

@Serializable
public data class DaytimeForecast(val precipitationChance: Double? = null)

@Serializable
public data class WeatherDay(
    val forecastStart: String,
    val conditionCode: String,
    val temperatureMax: Double,
    val temperatureMin: Double,
    val precipitationChance: Double = 0.0,
) {
    val day: LocalDate? get() = parseWorkspaceDay(forecastStart)
}

@Serializable
public data class WeatherCredit(val logo: String = "", val legal: String = "")

/** Apple Weather, read through the workspace server. Its logo and legal link have to be shown with it. */
@Serializable
public data class Weather(
    val current: CurrentWeather,
    val days: List<WeatherDay> = emptyList(),
    val attribution: WeatherCredit = WeatherCredit(),
)

public enum class Sky { Clear, PartlyCloudy, Cloudy, Fog, Drizzle, Rain, Thunder, Snow, Wind }

public fun skyFor(conditionCode: String): Sky {
    val code = conditionCode.lowercase()
    return when {
        "thunder" in code || "storm" in code && "snow" !in code -> Sky.Thunder
        listOf("snow", "flurr", "sleet", "blizzard", "ice", "frigid", "wintry", "hail").any { it in code } -> Sky.Snow
        "drizzle" in code -> Sky.Drizzle
        "rain" in code || "shower" in code -> Sky.Rain
        listOf("fog", "haze", "smok", "dust").any { it in code } -> Sky.Fog
        "wind" in code || "breez" in code -> Sky.Wind
        listOf("partly", "mostlyclear", "mostlysunny").any { it in code } -> Sky.PartlyCloudy
        "cloud" in code || "overcast" in code -> Sky.Cloudy
        else -> Sky.Clear
    }
}

/** The weather in the website's own words. */
public fun weatherWords(conditionCode: String): String = when (conditionCode) {
    "Clear" -> "Clear sky"
    "MostlyClear", "PartlyCloudy" -> "Partly cloudy"
    "MostlyCloudy", "Cloudy" -> "Cloudy"
    "Foggy" -> "Foggy"
    "Haze" -> "Hazy"
    "Smoky" -> "Smoky"
    "BlowingDust" -> "Blowing dust"
    "Breezy" -> "Breezy"
    "Windy" -> "Windy"
    "Frigid" -> "Frigid"
    "Hot" -> "Hot"
    "TropicalStorm" -> "Tropical storm"
    "Hurricane" -> "Hurricane"
    "Drizzle" -> "Drizzle"
    "Rain" -> "Rain"
    "HeavyRain" -> "Heavy rain"
    "FreezingDrizzle", "FreezingRain", "Sleet" -> "Freezing rain"
    "SunShowers", "ScatteredShowers", "Showers" -> "Rain showers"
    "Flurries", "Snow", "HeavySnow", "Blizzard", "BlowingSnow", "WintryMix" -> "Snow"
    "Thunderstorms", "IsolatedThunderstorms", "ScatteredThunderstorms", "StrongStorms", "SunThunderstorms" -> "Thunderstorms"
    "Hail" -> "Thunderstorm with hail"
    else -> "Weather condition unavailable"
}

/** The seven days the weather card shows: the week here begins on Saturday. */
public fun weatherWeek(today: LocalDate): List<LocalDate> {
    val first = today.minusDays(((today.dayOfWeek.value + 1) % 7).toLong())
    return List(7) { first.plusDays(it.toLong()) }
}

@Serializable
public data class InboxItem(
    val id: Int,
    val title: String = "",
    val body: String = "",
    @SerialName("client_logo_url") val logoUrl: String? = null,
    @SerialName("action_url") val actionUrl: String? = null,
    @SerialName("created_at") val createdRaw: String? = null,
    @SerialName("read_at") val readRaw: String? = null,
    @SerialName("is_reminder") val isReminder: Boolean = false,
) {
    val isUnread: Boolean get() = readRaw == null
}

/** `GET /workspace/notifications/inbox?version=`: with the last version it answers `unchanged` and no list. */
@Serializable
public data class Inbox(
    val items: List<InboxItem> = emptyList(),
    val unreadCount: Int = 0,
    val version: String? = null,
    val unchanged: Boolean = false,
)

@Serializable
public data class SectionUpdates(
    @Serializable(with = CountsBySection::class) val counts: Map<String, Int> = emptyMap(),
    @Serializable(with = CountsBySection::class) val through: Map<String, Int> = emptyMap(),
    @Serializable(with = CountsBySection::class) val clients: Map<String, Int> = emptyMap(),
) {
    public fun unread(tool: Tool): Int = counts[tool.id] ?: 0
    val production: Int get() = counts["production"] ?: 0
}

internal object CountsBySection : PhpMapSerializer<Int>(kotlinx.serialization.serializer<Int>())
