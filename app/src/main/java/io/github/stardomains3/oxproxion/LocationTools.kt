package io.github.stardomains3.oxproxion

import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.google.openlocationcode.OpenLocationCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

/** The device location and plus-code conversion behind the model's location tools. */
internal object LocationTools {
    /**
     * Waits up to 30 seconds for a GPS fix of 10 m or better, then falls back to the last
     * network location. Always resumes with text for the model, including on failure.
     */
    suspend fun fetchCurrentLocation(context: Context): String {
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { continuation ->
                val locationManager =
                    context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

                val isGpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                val isNetworkEnabled =
                    locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)

                if (!isGpsEnabled && !isNetworkEnabled) {
                    continuation.resume("Location is disabled on the device. Please enable it in settings.")
                    return@suspendCancellableCoroutine
                }

                val handler = Handler(Looper.getMainLooper())
                val timeoutMillis = 30000L
                val desiredAccuracyMeters = 10f

                val locationListener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        if (location.hasAccuracy() && location.accuracy <= desiredAccuracyMeters) {
                            cleanup()
                            continuation.resume(buildLocationResult(location))
                        }
                        // If accuracy > 10m, we just keep listening (like old app)
                    }

                    override fun onProviderDisabled(provider: String) {
                        if (provider == LocationManager.GPS_PROVIDER && locationManager.isProviderEnabled(
                                LocationManager.NETWORK_PROVIDER
                            )
                        ) {
                            // GPS turned off mid-search, fallback handled by timeout
                        } else if (!locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                            cleanup()
                            continuation.resume("Location provider was disabled during search.")
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

                    private fun cleanup() {
                        handler.removeCallbacksAndMessages(null)
                        try {
                            locationManager.removeUpdates(this)
                        } catch (e: Exception) {
                            e.rethrowIfCancelled()
                        }
                    }
                }

                val timeoutRunnable = Runnable {
                    try {
                        locationManager.removeUpdates(locationListener)
                    } catch (e: Exception) {
                        e.rethrowIfCancelled()
                    }

                    // Fallback to Network Provider (equivalent to your doLocation2())
                    if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                        try {
                            val lastNetLocation =
                                locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                            if (lastNetLocation != null) {
                                continuation.resume(buildLocationResult(lastNetLocation))
                            } else {
                                continuation.resume("GPS timed out (accuracy not met) and no Network location was available.")
                            }
                        } catch (e: SecurityException) {
                            continuation.resume("GPS timed out and Network location permission was denied.")
                        }
                    } else {
                        continuation.resume("Location request timed out (accuracy not met within 40 seconds) and no fallback was available.")
                    }
                }

                handler.postDelayed(timeoutRunnable, timeoutMillis)

                try {
                    if (isGpsEnabled) {
                        locationManager.requestLocationUpdates(
                            LocationManager.GPS_PROVIDER,
                            1000L,
                            0f,
                            locationListener
                        )
                    } else if (isNetworkEnabled) {
                        // If GPS is off entirely, just use Network immediately
                        locationManager.requestLocationUpdates(
                            LocationManager.NETWORK_PROVIDER,
                            1000L,
                            0f,
                            locationListener
                        )
                    }
                } catch (e: SecurityException) {
                    handler.removeCallbacksAndMessages(null)
                    continuation.resume("Location permission denied during request.")
                }

                continuation.invokeOnCancellation {
                    handler.removeCallbacksAndMessages(null)
                    try {
                        locationManager.removeUpdates(locationListener)
                    } catch (e: Exception) {
                        e.rethrowIfCancelled()
                    }
                }
            }
        }
    }

    private fun buildLocationResult(location: Location): String {
        val plusCode = OpenLocationCode.encode(location.latitude, location.longitude)
        val lat = location.latitude.toString()
        val lon = location.longitude.toString()
        val lsds = location.provider.toString()
        val acc = location.accuracy.toString()

        val timeLong = try {
            location.time
        } catch (e: Exception) {
            System.currentTimeMillis()
        }
        val date = Date(timeLong)
        val dateFormat = SimpleDateFormat("EEE, d MMM yyyy HH:mm:ss Z", Locale.getDefault())
        val formattedTime = dateFormat.format(date)

        val osm = "http://www.openstreetmap.org/?lat=$lat&lon=$lon&zoom=17"
        val apple1 = URLEncoder.encode("$lat,$lon", "UTF-8")
        val apple = "https://maps.apple.com/?q=$apple1"
        val google1 = URLEncoder.encode(plusCode, "UTF-8")
        val google = "https://maps.google.com/?q=$google1"

        return "My Location(via $lsds) @: $formattedTime:\n\nPlus Code: $plusCode\n\n$lat,$lon\n\n$apple\n\n$google\n\n$osm\n\naccuracy: $acc meters"
    }

    /**
     * Performs the conversion between Plus Codes and Coordinates.
     * Uses the explicit getter methods from the OpenLocationCode.CodeArea documentation.
     */
    fun performPlusCodeConversion(
        action: String?,
        lat: Double?,
        lng: Double?,
        plusCode: String?
    ): String {
        return try {
            when (action) {
                "encode" -> {
                    if (lat != null && lng != null) {
                        // Static method: encode(double, double)
                        val code = OpenLocationCode.encode(lat, lng)
                        "Encoded Plus Code: $code"
                    } else {
                        "Error: 'encode' requires both 'latitude' and 'longitude' as numbers."
                    }
                }

                "decode" -> {
                    if (!plusCode.isNullOrBlank()) {
                        // Static method: decode(String) -> returns CodeArea object
                        val area = OpenLocationCode.decode(plusCode)

                        // Using the exact method names from the CodeArea documentation provided
                        val centerLat = area.centerLatitude
                        val centerLng = area.centerLongitude

                        "Decoded Coordinates: Latitude $centerLat, Longitude $centerLng"
                    } else {
                        "Error: 'decode' requires a 'plus_code' string."
                    }
                }

                else -> "Error: Invalid action. Please use 'encode' or 'decode'."
            }
        } catch (e: IllegalArgumentException) {
            // This happens if the Plus Code string is malformed
            "Error: The provided Plus Code is invalid."
        } catch (e: Exception) {
            "Error during conversion: ${e.message}"
        }
    }
}
