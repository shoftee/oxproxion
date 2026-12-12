package io.github.stardomains3.oxproxion

import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

// The tools in front of LocationTools: where the device is, and plus-code conversion.

internal val getLocationTool = ChatTool(
    name = "get_location",
    description = "Gets the user's current precise location, including Plus Code, latitude/longitude, timestamp, accuracy, and map links (Apple, Google, OpenStreetMap). Use when the user asks where they are, to share their location, or for any task requiring their current coordinates.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {}
        putJsonArray("required") {}
    },
    decodesArguments = false,
    failure = { "Error checking location permissions: ${it.message}" },
) {
    val hasFine = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    val hasCoarse = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    if (!hasFine && !hasCoarse) {
        "Permission denied: Location permission has not been granted to the app. Please ask the user to grant location permission in app settings."
    } else {
        LocationTools.fetchCurrentLocation(context)
    }
}

internal val processPlusCodeTool = ChatTool(
    name = "process_plus_code",
    description = "A utility to convert between Plus Codes and geographic coordinates. Use 'encode' to turn lat/long into a Plus Code, or 'decode' to turn a Plus Code back into coordinates.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("action") {
                put("type", "string")
                put("enum", buildJsonArray {
                    add("encode")
                    add("decode")
                })
                put(
                    "description",
                    "The operation to perform: 'encode' or 'decode'."
                )
            }
            putJsonObject("latitude") {
                put("type", "number")
                put("description", "Latitude. Required for 'encode'.")
            }
            putJsonObject("longitude") {
                put("type", "number")
                put("description", "Longitude. Required for 'encode'.")
            }
            putJsonObject("plus_code") {
                put("type", "string")
                put("description", "The Plus Code string. Required for 'decode'.")
            }
        }
        putJsonArray("required") { add(JsonPrimitive("action")) }
    },
    failure = { "Error parsing plus code arguments: ${it.message}" },
) { arguments ->
    val action = arguments["action"]?.jsonPrimitive?.content
    val lat = arguments["latitude"]?.jsonPrimitive?.doubleOrNull
    val lng = arguments["longitude"]?.jsonPrimitive?.doubleOrNull
    val plusCode = arguments["plus_code"]?.jsonPrimitive?.contentOrNull

    // Pass to the helper logic
    LocationTools.performPlusCodeConversion(action, lat, lng, plusCode)
}
