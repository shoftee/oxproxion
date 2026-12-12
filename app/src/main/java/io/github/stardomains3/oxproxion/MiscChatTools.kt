package io.github.stardomains3.oxproxion

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

// Tools that need nothing but the clock.

internal val getCurrentDatetimeTool = ChatTool(
    name = "get_current_datetime",
    description = "Gets the current date and time including day of week, date, time with seconds, and UTC offset. Returns (JSON string) both human-readable strings and structured numeric data, plus ISO 8601 formatted datetime with UTC offset",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            // No parameters needed - gets current device time
        }
        putJsonArray("required") {
            // Empty - no required parameters
        }
    },
    decodesArguments = false,
    failure = { "Error getting date/time: ${it.message}" },
) {
    val now = Date()
    val calendar = Calendar.getInstance()

    // Get day of week
    val dayFormat = SimpleDateFormat("EEEE", Locale.getDefault())
    val dayOfWeek = dayFormat.format(now)

    // Get date components
    val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    val fullFormat =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault())

    // Get timezone info
    val timeZone = calendar.timeZone
    val utcOffset =
        timeZone.getOffset(now.time) / 1000 / 60 // offset in minutes
    val utcOffsetHours = utcOffset / 60
    val utcOffsetMinutes = Math.abs(utcOffset) % 60
    val utcOffsetSign = if (utcOffset >= 0) "+" else "-"
    // The locale String.format falls back to when given none, spelled out for lint.
    val utcOffsetString = String.format(
        Locale.getDefault(Locale.Category.FORMAT),
        "%s%02d:%02d",
        utcOffsetSign,
        Math.abs(utcOffsetHours),
        utcOffsetMinutes
    )

    // Build structured response
    val resultJson = buildJsonObject {
        put("day_of_week", JsonPrimitive(dayOfWeek))
        put("date", JsonPrimitive(dateFormat.format(now)))
        put("time", JsonPrimitive(timeFormat.format(now)))
        put(
            "datetime_iso",
            JsonPrimitive(fullFormat.format(now) + utcOffsetString)
        )
        put("year", JsonPrimitive(calendar.get(Calendar.YEAR)))
        put(
            "month",
            JsonPrimitive(calendar.get(Calendar.MONTH) + 1)
        ) // Calendar months are 0-indexed
        put("day_of_month", JsonPrimitive(calendar.get(Calendar.DAY_OF_MONTH)))
        put("hour", JsonPrimitive(calendar.get(Calendar.HOUR_OF_DAY)))
        put("minute", JsonPrimitive(calendar.get(Calendar.MINUTE)))
        put("second", JsonPrimitive(calendar.get(Calendar.SECOND)))
        put("timezone_id", JsonPrimitive(timeZone.id))
        put("timezone_display", JsonPrimitive(timeZone.displayName))
        put("utc_offset", JsonPrimitive(utcOffsetString))
        put("is_daylight_time", JsonPrimitive(timeZone.inDaylightTime(now)))
    }

    resultJson.toString()
}

internal val waitTool = ChatTool(
    name = "wait",
    description = "Pauses execution for a specified number of seconds. Use this when the user asks you to wait, delay, or perform an action repeatedly over time (e.g., 'check every minute', 'wait 30 seconds', 'do this for each of the next 4 minutes'). Minimum: 10 seconds, Maximum: 600 seconds (10 minutes).",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("seconds") {
                put("type", "integer")
                put(
                    "description",
                    "Number of seconds to wait. Must be between 10 and 600 (10 minutes)."
                )
                put("minimum", 10)
                put("maximum", 600)
            }
            putJsonObject("reason") {
                put("type", "string")
                put(
                    "description",
                    "Optional: Brief description of why the wait is needed (e.g., 'Waiting before next check', 'Delay before repeating search')."
                )
            }
        }
        putJsonArray("required") { add(JsonPrimitive("seconds")) }
    },
    failure = { "Error executing wait: ${it.message}" },
) { arguments ->
    val seconds = arguments["seconds"]?.jsonPrimitive?.intOrNull
    val reason = arguments["reason"]?.jsonPrimitive?.contentOrNull

    if (seconds != null && seconds in 10..600) {
        val displayReason = if (!reason.isNullOrBlank()) " ($reason)" else ""
        toast("Waiting for $seconds seconds$displayReason...")

        // Use delay to pause execution
        delay((seconds * 1000L).milliseconds)

        "Waited for $seconds seconds successfully$displayReason. The wait has completed."
    } else {
        "Error: Invalid seconds value. Must be between 10 and 600."
    }
}
