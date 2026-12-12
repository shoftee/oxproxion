package io.github.stardomains3.oxproxion

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Fills in the `{{ox...}}` placeholders a prompt or system message may contain:
 * `{{oxdate}}`, `{{oxtime}}`, `{{oxdatetime}}` and `{{oxhdt}}` (a date and time for reading).
 * Anything else in that form is left as written.
 */
class PromptVariables {
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val datetimeFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).apply {
        timeZone = TimeZone.getDefault()
    }
    private val humanFmt = SimpleDateFormat("MMMM d, yyyy 'at' h:mm a", Locale.getDefault()).apply {
        timeZone = TimeZone.getDefault()
    }

    fun substitute(input: String): String {
        // Nearly every prompt has no placeholders; skip the regex for those.
        if (!input.contains("{{ox")) return input

        val now = Date()
        return input.replace(Regex("""\{\{ox(\w+)\}\}""")) { match ->
            when (match.groupValues[1].lowercase()) {
                "date" -> dateFmt.format(now)
                "time" -> timeFmt.format(now)
                "datetime" -> datetimeFmt.format(now)
                "hdt" -> humanFmt.format(now)
                else -> match.value
            }
        }
    }
}
