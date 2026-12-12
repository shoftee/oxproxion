package io.github.stardomains3.oxproxion

import io.github.stardomains3.oxproxion.SharedPreferencesHelper.Companion.LAN_PROVIDER_OMLX
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.net.URLEncoder
import java.util.Locale

/**
 * The web search back ends the model can call as tools: Brave (LLM context, news, places),
 * Exa, and the search endpoint of an oMLX server on the LAN.
 *
 * The clients are asked for on every request because the view model replaces them when
 * network settings change.
 */
internal class SearchClients(
    private val prefs: SharedPreferencesHelper,
    private val publicClient: () -> HttpClient,
    private val lanClient: () -> HttpClient,
) {
    /**
     * Web search via the oMLX server's configured search provider (Brave/SearXNG/DDGS —
     * whatever is set in oMLX settings). The server holds the API key; the app needs none.
     */
    suspend fun searchViaOmlxWebSearch(query: String): String =
        withContext(Dispatchers.IO) {
            val lanEndpoint = prefs.getLanEndpoint()
                ?: return@withContext "Error: LAN endpoint not configured."
            val lanProvider = prefs.getLanProvider()
            if (lanProvider != LAN_PROVIDER_OMLX) {
                return@withContext "Error: Web search is only available when the LAN provider is oMLX."
            }

            try {
                val response = lanClient().post("$lanEndpoint/v1/web/search") {
                    header("Authorization", prefs.lanAuthHeaderValue())
                    contentType(ContentType.Application.Json)
                    setBody(buildJsonObject {
                        put("query", JsonPrimitive(query))
                        put("max_results", 5)
                    })
                }

                if (!response.status.isSuccess()) {
                    val errorBody = response.errorDetails()
                    return@withContext "Web search failed: ${response.status} - $errorBody"
                }

                val body = response.body<JsonObject>()
                if (body["ok"]?.jsonPrimitive?.booleanOrNull != true) {
                    return@withContext "Web search failed: server returned ok=false or unexpected response."
                }

                val results = body["results"]?.jsonArray
                if (results.isNullOrEmpty()) {
                    return@withContext "No results found for: $query"
                }

                // Budget: 5 results, ~1200 chars of content each = ~6k chars worst case,
                // comfortably under the model's context alongside a conversation.
                val perResultContentLimit = 1200

                val sb = StringBuilder()
                sb.appendLine("## Web Search Results for: \"$query\" (provider: ${body["provider"]?.jsonPrimitive?.content ?: "unknown"})")
                sb.appendLine()

                results.forEachIndexed { index, element ->
                    val r = element.jsonObject
                    val title = r["title"]?.jsonPrimitive?.content ?: "Untitled"
                    val url = r["url"]?.jsonPrimitive?.content ?: ""
                    // Snippets come back with HTML tags (<strong> etc.) — strip so the
                    // model doesn't echo markup into its answer
                    val snippet = stripSimpleHtml(r["snippet"]?.jsonPrimitive?.contentOrNull ?: "")

                    sb.appendLine("### ${index + 1}. $title")
                    sb.appendLine("URL: $url")
                    if (snippet.isNotBlank()) sb.appendLine("Summary: $snippet")

                    val contentError = r["content_error"]?.jsonPrimitive?.contentOrNull
                    if (!contentError.isNullOrBlank()) {
                        sb.appendLine("Full content unavailable: $contentError")
                    } else {
                        val content =
                            stripSimpleHtml(r["content"]?.jsonPrimitive?.contentOrNull ?: "")
                        if (content.isNotBlank()) {
                            val truncatedNote =
                                if (r["content_truncated"]?.jsonPrimitive?.booleanOrNull == true) {
                                    "\n[...content truncated by server]"
                                } else if (content.length > perResultContentLimit) {
                                    "\n[...content truncated: ${content.length} chars total. Ask again if you need more.]"
                                } else ""
                            sb.appendLine(content.take(perResultContentLimit) + truncatedNote)
                        }
                    }
                    sb.appendLine()
                }

                sb.toString()
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                "Error: Web search failed – ${e.message}"
            }
        }

    /** Minimal HTML tag stripper for search snippets/content (no Jsoup dependency needed). */
    private fun stripSimpleHtml(s: String): String =
        s.replace(Regex("<[^>]+>"), "")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("\\s+"), " ")   // collapse whitespace — page dumps have tons of it
            .trim()

    suspend fun searchNearbyPlaces(
        query: String,
        latitude: Double?,
        longitude: Double?,
        radius: Int,
        location: String? // Add this parameter
    ): String {
        return withContext(Dispatchers.IO) {
            try {
                val apiKey = braveApiKey()
                val url = bravePlaceSearchUrl(
                    query, latitude, longitude, radius, location,
                    placeSearchUnits(Locale.getDefault().country)
                )
                val response = braveGet(url, apiKey)

                if (!response.status.isSuccess()) {
                    val errorBody = response.errorDetails()
                    return@withContext "Brave Place Search Error: ${response.status} – $errorBody"
                }

                val data = response.body<JsonObject>()
                val resultsArray = data["results"]?.jsonArray

                if (resultsArray == null || resultsArray.isEmpty()) {
                    return@withContext "No nearby places found for: $query"
                }

                val sb = StringBuilder()
                // Dynamic header based on search type
                if (!location.isNullOrBlank()) {
                    sb.appendLine("## Places for: \"$query\" near $location")
                } else {
                    sb.appendLine("## Nearby Places for: \"$query\" (within ${radius}m)")
                }
                sb.appendLine()

                resultsArray.forEachIndexed { index, element ->
                    val result = element.jsonObject
                    val title = result["title"]?.jsonPrimitive?.content ?: "Untitled"
                    val address =
                        result["postal_address"]?.jsonObject?.get("displayAddress")?.jsonPrimitive?.contentOrNull
                            ?: ""

                    // Extract Coordinates
                    val coordinatesArray = result["coordinates"]?.jsonArray
                    val placeLat = coordinatesArray?.get(0)?.jsonPrimitive?.doubleOrNull
                    val placeLng = coordinatesArray?.get(1)?.jsonPrimitive?.doubleOrNull

                    // Generate Google Maps Link
                    val mapsLink = if (placeLat != null && placeLng != null) {
                        "https://www.google.com/maps/search/?api=1&query=$placeLat,$placeLng"
                    } else {
                        // Fallback to website if coordinates are missing
                        result["url"]?.jsonPrimitive?.contentOrNull ?: ""
                    }
                    val appleMapsLink = if (placeLat != null && placeLng != null) {
                        "https://maps.apple.com/?q=$placeLat,$placeLng"
                    } else {
                        ""
                    }
                    // ---------------------------------

                    val distance = result["distance"]?.jsonObject?.let { distObj ->
                        val value = distObj["value"]?.jsonPrimitive?.doubleOrNull
                        val distUnits = distObj["units"]?.jsonPrimitive?.contentOrNull ?: ""
                        if (value != null) "$value $distUnits" else ""
                    } ?: ""

                    val ratingObj = result["rating"]?.jsonObject
                    val ratingValue = ratingObj?.get("ratingValue")?.jsonPrimitive?.doubleOrNull
                    val reviewCount = ratingObj?.get("reviewCount")?.jsonPrimitive?.intOrNull
                    val ratingStr = if (ratingValue != null) {
                        if (reviewCount != null) "$ratingValue/5 ($reviewCount reviews)" else "$ratingValue/5"
                    } else ""

                    val priceRange = result["price_range"]?.jsonPrimitive?.contentOrNull ?: ""
                    val phone =
                        result["contact"]?.jsonObject?.get("telephone")?.jsonPrimitive?.contentOrNull
                            ?: ""

                    val website = result["url"]?.jsonPrimitive?.contentOrNull ?: ""

                    // Parse today's hours simply
                    val hoursStr =
                        result["opening_hours"]?.jsonObject?.get("current_day")?.jsonArray?.firstOrNull()?.jsonObject?.let { dayObj ->
                            val opens = dayObj["opens"]?.jsonPrimitive?.contentOrNull ?: ""
                            val closes = dayObj["closes"]?.jsonPrimitive?.contentOrNull ?: ""
                            if (opens.isNotBlank() && closes.isNotBlank()) "Today: $opens-$closes" else ""
                        } ?: ""

                    sb.appendLine("### ${index + 1}. $title")
                    if (address.isNotBlank()) sb.appendLine("Address: $address")
                    if (distance.isNotBlank()) sb.appendLine("Distance: $distance")
                    if (phone.isNotBlank()) sb.appendLine("Phone: $phone")
                    if (website.isNotBlank()) sb.appendLine("Website: $website")
                    if (mapsLink.isNotBlank()) sb.appendLine("Google Maps: $mapsLink")
                    if (appleMapsLink.isNotBlank()) sb.appendLine("Apple Maps: $appleMapsLink")
                    if (placeLat != null && placeLng != null) {
                        sb.appendLine("Coordinates: $placeLat, $placeLng")
                    }
                    if (ratingStr.isNotBlank()) sb.appendLine("Rating: $ratingStr")
                    if (priceRange.isNotBlank()) sb.appendLine("Price: $priceRange")
                    if (hoursStr.isNotBlank()) sb.appendLine("Hours: $hoursStr")
                    sb.appendLine()

                }

                sb.toString()
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                "Error: Brave Place Search failed – ${e.message}"
            }
        }
    }

    suspend fun searchBraveLlmContext(
        query: String,
        freshness: String?,
        count: Int,
        maxTokens: Int,
        threshold: String?,
        safesearch: String
    ): String {
        return withContext(Dispatchers.IO) {
            try {
                val apiKey = braveApiKey()
                val url =
                    braveLlmContextUrl(query, freshness, count, maxTokens, threshold, safesearch)
                val response = braveGet(url, apiKey)

                if (!response.status.isSuccess()) {
                    val errorBody = response.errorDetails()
                    return@withContext "Brave LLM Context Error: ${response.status} – $errorBody"
                }

                val data = response.body<JsonObject>()
                val generic = data["grounding"]?.jsonObject?.get("generic")?.jsonArray
                val sources = data["sources"]?.jsonObject

                if (generic == null || generic.isEmpty()) {
                    return@withContext "No relevant content found for: $query"
                }

                val sb = StringBuilder()
                sb.appendLine("## Web Context for: \"$query\"")
                if (!freshness.isNullOrBlank()) {
                    sb.appendLine("Freshness: ${freshnessLabel(freshness)}")
                }
                sb.appendLine()

                generic.forEachIndexed { index, element ->
                    val item = element.jsonObject
                    val url = item["url"]?.jsonPrimitive?.content ?: ""
                    val title = item["title"]?.jsonPrimitive?.content ?: "Untitled"
                    val snippets = item["snippets"]?.jsonArray
                        ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                        ?.filter { it.isNotBlank() }
                        ?: emptyList()

                    // Look up source metadata (age, hostname)
                    val sourceMeta = sources?.get(url)?.jsonObject
                    val hostname = sourceMeta?.get("hostname")?.jsonPrimitive?.contentOrNull ?: ""
                    val ageArray = sourceMeta?.get("age")?.jsonArray
                    // age array: [full date, YYYY-MM-DD, relative age, ISO 8601]
                    val age = ageArray?.getOrNull(2)?.jsonPrimitive?.contentOrNull
                        ?: ageArray?.getOrNull(1)?.jsonPrimitive?.contentOrNull
                        ?: ""

                    sb.appendLine("### ${index + 1}. $title")
                    if (hostname.isNotBlank()) sb.appendLine("Source: $hostname")
                    if (age.isNotBlank()) sb.appendLine("Age: $age")
                    sb.appendLine("URL: $url")
                    sb.appendLine()
                    snippets.forEach { snippet ->
                        sb.appendLine(snippet)
                        sb.appendLine()
                    }
                    sb.appendLine("---")
                    sb.appendLine()
                }

                sb.toString()
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                "Error: Brave LLM Context failed – ${e.message}"
            }
        }
    }

    /** Exa /search with highlights or page text per result, using the user's Exa API key. */
    suspend fun searchExa(
        query: String,
        numResults: Int,
        searchType: String?,
        category: String?,
        fullText: Boolean,
        maxCharacters: Int?,
        startPublished: String?,
        endPublished: String?,
        includeDomains: List<String>?,
        excludeDomains: List<String>?
    ): String = withContext(Dispatchers.IO) {
        try {
            val apiKey = prefs.getApiKeyFromPrefs(SharedPreferencesHelper.ALIAS_EXA)
            if (apiKey.isBlank()) return@withContext "Error: No Exa API key is set. The user can add one in Settings > Network & API."

            val requestBody = exaRequestBody(
                query, numResults, searchType, category, fullText, maxCharacters,
                startPublished, endPublished, includeDomains, excludeDomains
            )

            val response = publicClient().post("https://api.exa.ai/search") {
                header("x-api-key", apiKey)
                contentType(ContentType.Application.Json)
                setBody(requestBody)
            }

            if (!response.status.isSuccess()) {
                val errorBody = response.errorDetails()
                return@withContext "Exa Search Error: ${response.status} – $errorBody"
            }

            val results = response.body<JsonObject>()["results"]?.jsonArray
            if (results == null || results.isEmpty()) {
                return@withContext "No results found for: $query"
            }

            val sb = StringBuilder()
            sb.appendLine("## Exa Search Results for: \"$query\"")
            sb.appendLine()
            results.forEachIndexed { index, element ->
                val item = element.jsonObject
                val title = item["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: "Untitled"
                val url = item["url"]?.jsonPrimitive?.contentOrNull ?: ""
                val published = item["publishedDate"]?.jsonPrimitive?.contentOrNull?.take(10)
                val author = item["author"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

                sb.appendLine("### ${index + 1}. $title")
                sb.appendLine("URL: $url")
                if (!published.isNullOrBlank()) sb.appendLine("Published: $published")
                if (author != null) sb.appendLine("Author: $author")
                sb.appendLine()
                if (fullText) {
                    item["text"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?.let { sb.appendLine(it.trim()) }
                } else {
                    (item["highlights"] as? JsonArray)
                        ?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
                        ?.forEach { sb.appendLine(it); sb.appendLine() }
                }
                sb.appendLine()
                sb.appendLine("---")
                sb.appendLine()
            }
            sb.toString()
        } catch (e: Exception) {
            e.rethrowIfCancelled()
            "Error: Exa Search failed – ${e.message}"
        }
    }

    suspend fun searchBraveNews(
        query: String,
        freshness: String?,
        count: Int,
        safesearch: String
    ): String {
        return withContext(Dispatchers.IO) {
            try {
                val apiKey = braveApiKey()
                val response = braveGet(braveNewsUrl(query, freshness, count, safesearch), apiKey)

                if (!response.status.isSuccess()) {
                    val errorBody = response.errorDetails()
                    return@withContext "Brave News Error: ${response.status} – $errorBody"
                }

                val data = response.body<JsonObject>()

                // News endpoint returns results at the TOP LEVEL (not nested under "news")
                val resultsArray = data["results"]?.jsonArray ?: JsonArray(listOf())

                if (resultsArray.isEmpty()) {
                    return@withContext "No news articles found for: $query"
                }

                val sb = StringBuilder()
                sb.appendLine("## Brave News Results for: \"$query\"")
                if (!freshness.isNullOrBlank()) {
                    sb.appendLine("Freshness filter: ${freshnessLabel(freshness)}")
                }
                sb.appendLine()

                resultsArray.forEachIndexed { index, element ->
                    val result = element.jsonObject
                    val title = result["title"]?.jsonPrimitive?.content ?: "Untitled"
                    val url = result["url"]?.jsonPrimitive?.content ?: ""
                    val description = result["description"]?.jsonPrimitive?.content
                        ?: result["snippets"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.content
                        ?: ""

                    val extraSnippets = result["extra_snippets"]?.jsonArray
                        ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                        ?.filter { it.isNotBlank() }
                        ?: emptyList()

                    val publisher =
                        result["meta_url"]?.jsonObject?.get("hostname")?.jsonPrimitive?.content
                            ?: result["profile"]?.jsonObject?.get("name")?.jsonPrimitive?.content
                            ?: ""

                    // News uses "age" (e.g. "2 hours ago"); fall back to "page_age" (ISO date)
                    val pageAge = result["age"]?.jsonPrimitive?.content
                        ?: result["page_age"]?.jsonPrimitive?.content
                        ?: ""

                    val breaking = result["breaking"]?.jsonPrimitive?.booleanOrNull == true

                    sb.appendLine("### ${index + 1}. $title${if (breaking) " BREAKING" else ""}")
                    if (publisher.isNotBlank()) sb.appendLine("Source: $publisher")
                    if (pageAge.isNotBlank()) sb.appendLine("Published: $pageAge")
                    sb.appendLine("URL: $url")
                    if (description.isNotBlank()) sb.appendLine("Summary: $description")
                    if (extraSnippets.isNotEmpty()) {
                        extraSnippets.forEach { snippet ->
                            sb.appendLine("  • $snippet")
                        }
                    }
                    sb.appendLine()
                }

                sb.toString()
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                "Error: Brave News failed – ${e.message}"
            }
        }
    }

    private fun braveApiKey(): String = prefs.getApiKeyFromPrefs("brave_search_api_key")

    private suspend fun braveGet(url: String, apiKey: String): HttpResponse =
        publicClient().get(url) {
            header("Accept", "application/json")
            header("X-Subscription-Token", apiKey)
        }

    /** The body of a failed response, for the error text handed back to the model. */
    private suspend fun HttpResponse.errorDetails(): String = try {
        bodyAsText()
    } catch (e: Exception) {
        e.rethrowIfCancelled()
        "No details"
    }

    companion object {
        private const val BRAVE_API = "https://api.search.brave.com/res/v1"

        private fun braveUrl(path: String, query: String, params: StringBuilder.() -> Unit): String =
            StringBuilder("$BRAVE_API/$path").apply {
                append("?q=").append(URLEncoder.encode(query, "UTF-8"))
                params()
            }.toString()

        private fun StringBuilder.appendSafesearch(safesearch: String) {
            val safe =
                if (safesearch in listOf("off", "moderate", "strict")) safesearch else "moderate"
            append("&safesearch=").append(safe)
        }

        private fun StringBuilder.appendFreshness(freshness: String?) {
            if (!freshness.isNullOrBlank()) {
                append("&freshness=").append(URLEncoder.encode(freshness, "UTF-8"))
            }
        }

        fun braveLlmContextUrl(
            query: String,
            freshness: String?,
            count: Int,
            maxTokens: Int,
            threshold: String?,
            safesearch: String
        ): String = braveUrl("llm/context", query) {
            append("&count=").append(count.coerceIn(1, 50))
            append("&maximum_number_of_tokens=").append(maxTokens.coerceIn(1024, 32768))
            appendSafesearch(safesearch)
            appendFreshness(freshness)
            if (!threshold.isNullOrBlank() &&
                threshold in listOf("strict", "balanced", "lenient", "disabled")
            ) {
                append("&context_threshold_mode=").append(threshold)
            }
            append("&enable_source_metadata=true")
        }

        fun braveNewsUrl(query: String, freshness: String?, count: Int, safesearch: String): String =
            braveUrl("news/search", query) {
                append("&count=").append(count.coerceIn(1, 50))
                appendSafesearch(safesearch)
                appendFreshness(freshness)
                append("&extra_snippets=true")
            }

        /** A named [location] wins over coordinates; with neither, Brave gets the query alone. */
        fun bravePlaceSearchUrl(
            query: String,
            latitude: Double?,
            longitude: Double?,
            radius: Int,
            location: String?,
            units: String
        ): String = braveUrl("local/place_search", query) {
            if (!location.isNullOrBlank()) {
                append("&location=").append(URLEncoder.encode(location, "UTF-8"))
            } else if (latitude != null && longitude != null) {
                append("&latitude=").append(latitude)
                append("&longitude=").append(longitude)
                append("&radius=").append(radius)
            }
            append("&count=10")
            append("&units=").append(units)
        }

        fun placeSearchUnits(country: String): String =
            if (country == "US" || country == "LR" || country == "MM") "imperial" else "metric"

        fun freshnessLabel(freshness: String): String = when (freshness) {
            "pd" -> "Past Day"
            "pw" -> "Past Week"
            "pm" -> "Past Month"
            "py" -> "Past Year"
            else -> "Date Range: $freshness"
        }

        fun exaRequestBody(
            query: String,
            numResults: Int,
            searchType: String?,
            category: String?,
            fullText: Boolean,
            maxCharacters: Int?,
            startPublished: String?,
            endPublished: String?,
            includeDomains: List<String>?,
            excludeDomains: List<String>?
        ): JsonObject {
            // Exa takes ISO 8601 date-times; the model is asked for plain dates.
            fun isoDate(value: String?, endOfDay: Boolean): String? = when {
                value.isNullOrBlank() -> null
                value.contains('T') -> value
                endOfDay -> "${value}T23:59:59.999Z"
                else -> "${value}T00:00:00.000Z"
            }
            val dateless = category == "company" || category == "people"
            val chars = (maxCharacters ?: if (fullText) 5000 else 2000).coerceIn(500, 10000)

            return buildJsonObject {
                put("query", query)
                put("numResults", numResults.coerceIn(1, 25))
                put("type", searchType?.takeIf { it in listOf("auto", "fast", "deep") } ?: "auto")
                category?.let { put("category", it) }
                if (!dateless) {
                    isoDate(startPublished, endOfDay = false)?.let { put("startPublishedDate", it) }
                    isoDate(endPublished, endOfDay = true)?.let { put("endPublishedDate", it) }
                    excludeDomains?.let { list -> putJsonArray("excludeDomains") { list.forEach { add(it) } } }
                }
                includeDomains?.let { list -> putJsonArray("includeDomains") { list.forEach { add(it) } } }
                putJsonObject("contents") {
                    if (fullText) {
                        putJsonObject("text") { put("maxCharacters", chars) }
                    } else {
                        putJsonObject("highlights") {
                            put("query", query)
                            put("maxCharacters", chars)
                        }
                    }
                }
            }
        }
    }
}
