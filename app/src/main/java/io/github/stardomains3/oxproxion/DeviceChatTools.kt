package io.github.stardomains3.oxproxion

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import androidx.core.net.toUri
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

// Tools that hand a request to another app or change a device setting.

internal val setTimerTool = ChatTool(
    name = "set_timer",
    description = "Set a timer for a duration specified in minutes. Optionally provide a title to label the timer.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("minutes") {
                put("type", "integer")
                put(
                    "description",
                    "The total duration of the timer in minutes (e.g., 5 for '5 minutes', 142 for '2 hours and 22 minutes')."
                )
            }
            putJsonObject("title") {
                put("type", "string")
                put(
                    "description",
                    "Optional title or label for the timer (e.g., 'Pomodoro', 'Workout'). If not provided, defaults to 'Timer'."
                )
            }
        }
        putJsonArray("required") { add(JsonPrimitive("minutes")) }
    },
    failure = {
        val error = "Failed to set timer: Error parsing arguments."
        toast(error)
        error
    },
) { arguments ->
    val minutes = arguments["minutes"]?.jsonPrimitive?.intOrNull
    val title = arguments["title"]?.jsonPrimitive?.contentOrNull

    if (minutes != null && minutes > 0) {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, minutes * 60)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            putExtra(
                AlarmClock.EXTRA_MESSAGE,
                title ?: "Timer"
            )  // Use custom title or default
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        val displayTitle = title ?: "Timer"
        toast("Timer '$displayTitle' set for $minutes minutes.")
        "Timer '$displayTitle' was set successfully for $minutes minutes."
    } else {
        val error = "Failed to set timer: Invalid minutes value."
        toast(error)
        error
    }
}

internal val setAlarmTool = ChatTool(
    name = "set_alarm",
    description = "Sets an alarm for a specific time. Uses 24-hour format (hour 0-23). IMPORTANT: If the user does not explicitly specify AM or PM (or morning/afternoon/evening), you MUST ask them to clarify before calling this tool. For example, if they say 'set alarm for 7:10' or 'set alarm for 7', ask 'Would you like that for 7:10 AM or 7:10 PM?' and wait for their response. Only call this tool once the time is unambiguous.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("hour") {
                put("type", "integer")
                put(
                    "description",
                    "The hour for the alarm, in 24-hour format (0-23). Only provided after user has clarified AM/PM if it was ambiguous."
                )
            }
            putJsonObject("minutes") {
                put("type", "integer")
                put("description", "The minute for the alarm (0-59).")
            }
            putJsonObject("message") {
                put("type", "string")
                put("description", "An optional message for the alarm.")
            }
        }
        putJsonArray("required") {
            add(JsonPrimitive("hour"))
            add(JsonPrimitive("minutes"))
        }
    },
    failure = { "Failed to set alarm: Error parsing arguments." },
) { arguments ->
    val hour = arguments["hour"]?.jsonPrimitive?.intOrNull
    val minutes = arguments["minutes"]?.jsonPrimitive?.intOrNull
    val message = arguments["message"]?.jsonPrimitive?.content

    if (hour != null && hour in 0..23 && minutes != null && minutes in 0..59) {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minutes)
            message?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) }
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        "Alarm was set successfully for $hour:$minutes."
    } else {
        "Failed to set alarm: Invalid hour or minutes."
    }
}

internal val openAppTool = ChatTool(
    name = "open_app",
    description = "Launches an installed application or a specific Android Settings page. " +
            "1. For apps: Provide 'app_name' (e.g., 'Spotify') or 'package_name'. " +
            "2. For Settings: Provide 'settings_action' (e.g., 'android.provider.Settings.ACTION_WIFI_SETTINGS'). " +
            "If opening a settings page, do not provide app_name.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("app_name") {
                put("type", "string")
                put(
                    "description",
                    "Common name of the app to launch (e.g., 'Chrome', 'Maps')."
                )
            }
            putJsonObject("package_name") {
                put("type", "string")
                put(
                    "description",
                    "Optional: Specific package ID (e.g., 'com.whatsapp')."
                )
            }
            putJsonObject("settings_action") {
                put("type", "string")
                put(
                    "description",
                    "Optional: Android Settings Intent Action string (e.g., 'android.provider.Settings.ACTION_SECURITY_SETTINGS' for Lock Screen settings). Use this if the user asks for a specific settings page."
                )
            }
        }
        putJsonArray("required") {} // No single required param, logic handles the combo
    },
    failure = { "Error in open_app: ${it.localizedMessage}" },
) { arguments ->
    val pm = context.packageManager

    val settingsAction =
        arguments["settings_action"]?.jsonPrimitive?.contentOrNull
    val appName = arguments["app_name"]?.jsonPrimitive?.contentOrNull?.trim()
    val packageName = arguments["package_name"]?.jsonPrimitive?.contentOrNull

    // 1. Handle Specific Settings Page
    if (!settingsAction.isNullOrBlank()) {
        try {
            val intent = Intent(settingsAction).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                // Some settings intents need this flag to work from non-activity context
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            context.startActivity(intent)
            "Successfully opened settings page: $settingsAction"
        } catch (e: Exception) {
            e.rethrowIfCancelled()
            "Error opening settings page '$settingsAction'. It might not exist on this device. Error: ${e.message}"
        }
    }
    // 2. Handle Standard App Launch
    else {
        var resolvedPackage: String? = null

        // Try Package Name first
        if (!packageName.isNullOrBlank()) {
            resolvedPackage = try {
                pm.getPackageInfo(packageName, 0).packageName
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                null
            }
        }

        // Try Fuzzy Name Match
        if (resolvedPackage == null && !appName.isNullOrBlank()) {
            val mainIntent = Intent(
                Intent.ACTION_MAIN,
                null
            ).addCategory(Intent.CATEGORY_LAUNCHER)
            val apps = pm.queryIntentActivities(mainIntent, 0)

            val bestMatch = apps.map { it to it.loadLabel(pm).toString() }
                .filter { [_, label] ->
                    label.contains(
                        appName,
                        ignoreCase = true
                    )
                }
                .minByOrNull { [_, label] ->
                    when {
                        label.equals(appName, ignoreCase = true) -> 0
                        label.startsWith(appName, ignoreCase = true) -> 1
                        else -> 2
                    }
                }?.first

            resolvedPackage = bestMatch?.activityInfo?.packageName
        }

        // Launch
        if (resolvedPackage != null) {
            val launchIntent = pm.getLaunchIntentForPackage(resolvedPackage)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                "Successfully launched '$appName' (Package: $resolvedPackage)."
            } else {
                "Found package '$resolvedPackage', but it has no launcher activity."
            }
        } else {
            "Could not find an app named '$appName'. Try using 'search_list_apps' to find the package name."
        }
    }
}

internal val searchListAppsTool = ChatTool(
    name = "search_list_apps",
    description = "Lists installed applications that match a search query. Returns the App Label and Package Name. Use this to find the exact package name if 'open_app' fails to find an app by name.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("query") {
                put("type", "string")
                put(
                    "description",
                    "Search term to filter apps (e.g., 'chrome', 'cromite'). Searches both app names and package names."
                )
            }
        }
        putJsonArray("required") { add(JsonPrimitive("query")) }
    },
    failure = { "Error listing apps: ${it.message}" },
) { arguments ->
    val query = arguments["query"]?.jsonPrimitive?.contentOrNull ?: ""
    val pm = context.packageManager

    val mainIntent =
        Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
    val apps = pm.queryIntentActivities(mainIntent, 0)

    val results = buildJsonArray {
        apps.forEach { resolveInfo ->
            val label = resolveInfo.loadLabel(pm).toString()
            val pkg = resolveInfo.activityInfo.packageName

            // Filter by query (search label and package name)
            if (label.contains(query, ignoreCase = true) || pkg.contains(
                    query,
                    ignoreCase = true
                )
            ) {
                add(buildJsonObject {
                    put("label", JsonPrimitive(label))
                    put("package", JsonPrimitive(pkg))
                })
            }
        }
    }

    if (results.isNotEmpty()) {
        "Found matching apps: ${results.toString()}"
    } else {
        "No apps found matching '$query'."
    }
}

internal val setSoundModeTool = ChatTool(
    name = "set_sound_mode",
    description = "Gets or sets the device sound mode (Ring, Vibrate, or Silent). " +
            "If 'mode' is provided, it changes the setting. " +
            "If 'mode' is omitted, it simply returns the current sound mode. " +
            "Use this when the user asks to silence the phone, turn volume on, or check the ringer status.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("mode") {
                put("type", "string")
                put("enum", buildJsonArray {
                    add("normal")
                    add("vibrate")
                    add("silent")
                })
                put(
                    "description",
                    "The desired mode: 'normal' (ring), 'vibrate', or 'silent'. Leave empty to just check the current mode."
                )
            }
        }
        putJsonArray("required") {} // Mode is optional
    },
    failure = { "Error changing sound mode: ${it.localizedMessage}" },
) { arguments ->
    val audioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    val targetMode = arguments["mode"]?.jsonPrimitive?.contentOrNull

    // Helper function to read current state
    fun getCurrentMode(): String {
        return when (audioManager.ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> "normal"
            AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
            AudioManager.RINGER_MODE_SILENT -> "silent"
            else -> "unknown"
        }
    }

    if (targetMode.isNullOrBlank()) {
        // Just report current status
        "Current sound mode is: ${getCurrentMode()}."
    } else {
        // Change the mode
        val newMode = when (targetMode.lowercase()) {
            "normal" -> AudioManager.RINGER_MODE_NORMAL
            "vibrate" -> AudioManager.RINGER_MODE_VIBRATE
            "silent" -> AudioManager.RINGER_MODE_SILENT
            else -> -1
        }

        if (newMode != -1) {
            audioManager.ringerMode = newMode
            "Sound mode changed to '${targetMode.lowercase()}'. Current mode is now: ${getCurrentMode()}."
        } else {
            "Error: Invalid mode specified. Use 'normal', 'vibrate', or 'silent'."
        }
    }
}

internal val startNavigationTool = ChatTool(
    name = "start_navigation",
    description = "Launches Google Maps turn-by-turn navigation to a specified destination. You can specify the mode of transportation and things to avoid (like tolls or highways).",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("destination") {
                put("type", "string")
                put(
                    "description",
                    "The exact address, place name, or latitude/longitude coordinates to navigate to."
                )
            }
            putJsonObject("mode") {
                put("type", "string")
                put("enum", buildJsonArray {
                    add("d")
                    add("w")
                    add("b")
                    add("t")
                })
                put(
                    "description",
                    "Transportation mode: 'd' (driving - default), 'w' (walking), 'b' (bicycling), 't' (transit)."
                )
            }
            putJsonObject("avoid") {
                put("type", "string")
                put(
                    "description",
                    "Features to avoid, separated by a pipe character '|'. Options are 'tolls', 'highways', 'ferries' (e.g., 'tolls' or 'tolls|highways')."
                )
            }
        }
        putJsonArray("required") {
            add(JsonPrimitive("destination"))
        }
    },
    failure = { "Error launching navigation: ${it.message}" },
) { arguments ->
    val destination = arguments["destination"]?.jsonPrimitive?.content
    val mode =
        arguments["mode"]?.jsonPrimitive?.content ?: "d" // Default to driving
    val avoid = arguments["avoid"]?.jsonPrimitive?.content

    if (destination.isNullOrBlank()) {
        "Error: destination is required to start navigation."
    } else {
        // Encode the destination to safely handle spaces and special characters
        val encodedDestination = Uri.encode(destination)
        var uriString = "google.navigation:q=$encodedDestination&mode=$mode"

        if (!avoid.isNullOrBlank()) {
            uriString += "&avoid=$avoid"
        }

        val gmmIntentUri = uriString.toUri()
        val mapIntent = Intent(Intent.ACTION_VIEW, gmmIntentUri).apply {
            setPackage("com.google.android.apps.maps")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        // Verify Google Maps is installed before firing
        if (mapIntent.resolveActivity(context.packageManager) != null) {
            context.startActivity(mapIntent)
            "Navigation started to $destination."
        } else {
            // Fallback to general geo intent if Maps app isn't found
            val fallbackUri = "geo:0,0?q=$encodedDestination".toUri()
            val fallbackIntent = Intent(Intent.ACTION_VIEW, fallbackUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (fallbackIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(fallbackIntent)
                "Google Maps not found. Launched default map app for $destination."
            } else {
                "Error: No map application found on the device."
            }
        }
    }
}

internal val addCalendarEventTool = ChatTool(
    name = "add_calendar_event",
    description = "Adds an event to the user's calendar. Provide a title and start date/time; the AI will populate optional fields like location, description, all-day status, and end time as needed (e.g., default end to 1 hour after start for timed events, or next day for all-day). Dates/times should be in ISO 8601 format (e.g., '2023-10-05T14:30:00' for Oct 5, 2023 at 2:30 PM). If the user says a time without specifying AM/PM, ask them to clarify before calling this tool. If you need the current time to resolve a relative date (e.g., 'tomorrow', 'next Friday'), call get_current_datetime first.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("title") {
                put("type", "string")
                put("description", "The title of the calendar event.")
            }
            putJsonObject("location") {
                put("type", "string")
                put(
                    "description",
                    "Optional location for the event (e.g., 'Office' or 'Online'). AI can populate if not provided."
                )
            }
            putJsonObject("description") {
                put("type", "string")
                put(
                    "description",
                    "Optional description or notes for the event. AI can populate if not provided."
                )
            }
            putJsonObject("allDay") {
                put("type", "boolean")
                put(
                    "description",
                    "Whether the event is all-day (true) or timed (false, default). If true, ignores specific times in date/time strings."
                )
            }
            putJsonObject("startDateTime") {
                put("type", "string")
                put(
                    "description",
                    "Start date and time in ISO 8601 format (e.g., '2023-10-05T14:30:00'). Required; AI can infer/populate if user provides partial info."
                )
            }
            putJsonObject("endDateTime") {
                put("type", "string")
                put(
                    "description",
                    "Optional end date and time in ISO 8601 format. If not provided, defaults to 1 hour after start (timed events) or next day (all-day events). AI can populate."
                )
            }
        }
        putJsonArray("required") {
            add(JsonPrimitive("title"))
            add(JsonPrimitive("startDateTime"))
        }
    },
    failure = { e ->
        val error = "Failed to add calendar event: ${e.message}"
        toast(error)
        error
    },
) { arguments ->
    val title = arguments["title"]?.jsonPrimitive?.content ?: ""
    val location = arguments["location"]?.jsonPrimitive?.content ?: ""
    val description = arguments["description"]?.jsonPrimitive?.content ?: ""
    val allDay = arguments["allDay"]?.jsonPrimitive?.booleanOrNull ?: false
    val startDateTimeStr =
        arguments["startDateTime"]?.jsonPrimitive?.content ?: ""
    val endDateTimeStr = arguments["endDateTime"]?.jsonPrimitive?.content

    if (title.isBlank() || startDateTimeStr.isBlank()) {
        val error =
            "Failed to add calendar event: Title and start date/time are required."
        toast(error)
        error
    } else {
        val dateFormat =
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault())
        val startMillis = try {
            dateFormat.parse(startDateTimeStr)?.time
                ?: throw Exception("Invalid start date/time format")
        } catch (e: Exception) {
            e.rethrowIfCancelled()
            throw Exception("Failed to parse start date/time: ${e.message}")
        }

        val calendar = Calendar.getInstance()
        calendar.timeInMillis = startMillis

        val [dtStart, dtEnd] = if (allDay) {
            // For all-day: Set to start of day, end to end of day (or next day if no end provided)
            calendar.set(Calendar.HOUR_OF_DAY, 0)
            calendar.set(Calendar.MINUTE, 0)
            calendar.set(Calendar.SECOND, 0)
            calendar.set(Calendar.MILLISECOND, 0)
            val start = calendar.timeInMillis
            val end = if (endDateTimeStr != null) {
                val endMillis = try {
                    dateFormat.parse(endDateTimeStr)?.time
                        ?: throw Exception("Invalid end date/time format")
                } catch (e: Exception) {
                    e.rethrowIfCancelled()
                    throw Exception("Failed to parse end date/time: ${e.message}")
                }
                val endCal = Calendar.getInstance()
                endCal.timeInMillis = endMillis
                endCal.set(Calendar.HOUR_OF_DAY, 0)
                endCal.set(Calendar.MINUTE, 0)
                endCal.set(Calendar.SECOND, 0)
                endCal.set(Calendar.MILLISECOND, 0)
                endCal.timeInMillis
            } else {
                start + (24 * 60 * 60 * 1000)  // Next day
            }
            Pair(start, end)
        } else {
            // For timed: Use exact times, default end to 1 hour after start
            val start = calendar.timeInMillis
            val end = if (endDateTimeStr != null) {
                try {
                    dateFormat.parse(endDateTimeStr)?.time
                        ?: throw Exception("Invalid end date/time format")
                } catch (e: Exception) {
                    e.rethrowIfCancelled()
                    throw Exception("Failed to parse end date/time: ${e.message}")
                }
            } else {
                start + (60 * 60 * 1000)  // 1 hour later
            }
            Pair(start, end)
        }

        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            if (location.isNotBlank()) putExtra(
                CalendarContract.Events.EVENT_LOCATION,
                location
            )
            if (description.isNotBlank()) putExtra(
                CalendarContract.Events.DESCRIPTION,
                description
            )
            putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, allDay)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, dtStart)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, dtEnd)

            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        val eventSummary =
            "Event '$title' added to calendar (${if (allDay) "all-day" else "timed"})."
        toast(eventSummary)
        eventSummary
    }
}
