package io.github.stardomains3.oxproxion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationToolsTest {

    private fun convert(
        action: String?,
        lat: Double? = null,
        lng: Double? = null,
        plusCode: String? = null
    ) = LocationTools.performPlusCodeConversion(action, lat, lng, plusCode)

    @Test
    fun `encode returns the plus code`() {
        assertEquals("Encoded Plus Code: 8FVC9G8F+6X", convert("encode", 47.365590, 8.524997))
    }

    @Test
    fun `encode needs both coordinates`() {
        val error = "Error: 'encode' requires both 'latitude' and 'longitude' as numbers."
        assertEquals(error, convert("encode", lat = 47.0))
        assertEquals(error, convert("encode", lng = 8.0))
    }

    @Test
    fun `decode returns the centre of the code area`() {
        val result = convert("decode", plusCode = "8FVC9G8F+6X")
        val match = Regex("""Decoded Coordinates: Latitude (\S+), Longitude (\S+)""").matchEntire(result)
        assertTrue("unexpected result: $result", match != null)
        assertEquals(47.3656, match!!.groupValues[1].toDouble(), 0.0002)
        assertEquals(8.5250, match.groupValues[2].toDouble(), 0.0002)
    }

    @Test
    fun `decode needs a code`() {
        val error = "Error: 'decode' requires a 'plus_code' string."
        assertEquals(error, convert("decode"))
        assertEquals(error, convert("decode", plusCode = "  "))
    }

    @Test
    fun `malformed code is reported as invalid`() {
        assertEquals("Error: The provided Plus Code is invalid.", convert("decode", plusCode = "not a code"))
    }

    @Test
    fun `unknown action is rejected`() {
        val error = "Error: Invalid action. Please use 'encode' or 'decode'."
        assertEquals(error, convert("reverse", 1.0, 2.0, "8FVC9G8F+6X"))
        assertEquals(error, convert(null))
    }
}
