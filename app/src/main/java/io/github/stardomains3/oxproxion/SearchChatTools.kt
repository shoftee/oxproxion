package io.github.stardomains3.oxproxion

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

// Tools that search the web: Brave, Exa, and the search endpoint of an oMLX server.

internal val webSearchTool = ChatTool(
    name = "web_search",
    description = "Search the web using the oMLX server's configured web search provider. Returns titles, URLs, snippets, and page excerpts. Use for current events, facts, or anything requiring up-to-date information.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("query") {
                put("type", "string")
                put("description", "The search query. Be specific and concise.")
            }
        }
        putJsonArray("required") { add(JsonPrimitive("query")) }
    },
    failure = { "Error: Failed to search – ${it.message}" },
) { arguments ->
    val query = arguments["query"]?.jsonPrimitive?.content
    if (query.isNullOrBlank()) {
        "Error: No search query provided."
    } else {
        searchClients.searchViaOmlxWebSearch(query)
    }
}

internal val braveSearchTool = ChatTool(
    name = "brave_search",
    description = "Search the web and get pre-extracted page content optimized for AI. Returns actual text chunks from relevant pages (not just snippets), including tables, code, and structured data. Use this for factual questions, research, how-tos, technical questions, and any query where you need real content to answer from. For breaking news use brave_news. For finding physical places use brave_places.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("query") {
                put("type", "string")
                put(
                    "description",
                    "The search query (1-400 chars, max 50 words). Be specific and concise."
                )
            }
            putJsonObject("freshness") {
                put("type", "string")
                put(
                    "description",
                    "Time filter. 'pd' (past day), 'pw' (past week), 'pm' (past month), 'py' (past year), or 'YYYY-MM-DDtoYYYY-MM-DD'. Leave blank for no filter."
                )
            }
            putJsonObject("count") {
                put("type", "integer")
                put(
                    "description",
                    "Max URLs to consider, 1-50. Default 10. Use 5 for simple factual lookups, 50 for deep research."
                )
            }
            putJsonObject("max_tokens") {
                put("type", "integer")
                put(
                    "description",
                    "Approximate max tokens of extracted content to return, 1024-32768. Default 4096. Use 2048 for simple factual lookups, 8192 for standard research, 16384+ for deep multi-source research. Higher values = more context but slower and more expensive."
                )
            }

            putJsonObject("threshold") {
                put("type", "string")
                put("enum", buildJsonArray {
                    add("strict")
                    add("balanced")
                    add("lenient")
                    add("disabled")
                })
                put(
                    "description",
                    "Relevance threshold. 'strict' for precision (fewer, more relevant), 'lenient' for recall (more, possibly less relevant). Leave blank for API default."
                )
            }
            putJsonObject("safesearch") {
                put("type", "string")
                put("enum", buildJsonArray {
                    add("off")
                    add("moderate")
                    add("strict")
                })
                put("description", "Adult content filter. Default 'moderate'.")
            }
        }
        putJsonArray("required") { add(JsonPrimitive("query")) }
    },
    failure = { "Error: Failed to search with Brave LLM Context – ${it.message}" },
) { arguments ->
    val query = arguments["query"]?.jsonPrimitive?.content
    val freshness = arguments["freshness"]?.jsonPrimitive?.contentOrNull
    val count = arguments["count"]?.jsonPrimitive?.intOrNull ?: 10
    val maxTokens = arguments["max_tokens"]?.jsonPrimitive?.intOrNull ?: 4096
    val threshold = arguments["threshold"]?.jsonPrimitive?.contentOrNull
    val safesearch =
        arguments["safesearch"]?.jsonPrimitive?.contentOrNull ?: "moderate"

    if (query.isNullOrBlank()) {
        "Error: No search query provided."
    } else {
        searchClients.searchBraveLlmContext(
            query,
            freshness,
            count,
            maxTokens,
            threshold,
            safesearch
        )
    }
}

internal val braveNewsTool = ChatTool(
    name = "brave_news",
    description = "Search a dedicated news index for recent articles from trusted outlets worldwide. Returns article titles, publishers, publication ages, and summaries. Use this for breaking news, current events, recent developments, and anything time-sensitive. For general web research use brave_search instead.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("query") {
                put("type", "string")
                put(
                    "description",
                    "The news search query (1-400 chars, max 50 words). Be specific and concise."
                )
            }
            putJsonObject("freshness") {
                put("type", "string")
                put(
                    "description",
                    "Time filter for articles. Valid values: 'pd' (past day), 'pw' (past week), 'pm' (past month), 'py' (past year), or a date range like '2024-01-01to2024-06-30'. Leave blank for no time filter. Strongly recommended for news queries."
                )
            }
            putJsonObject("count") {
                put("type", "integer")
                put(
                    "description",
                    "Number of articles to return, 1-50. Default 20."
                )
            }
            putJsonObject("safesearch") {
                put("type", "string")
                put("enum", buildJsonArray {
                    add("off")
                    add("moderate")
                    add("strict")
                })
                put("description", "Adult content filter. Default 'moderate'.")
            }
        }
        putJsonArray("required") { add(JsonPrimitive("query")) }
    },
    failure = { "Error: Failed to search Brave News – ${it.message}" },
) { arguments ->
    val query = arguments["query"]?.jsonPrimitive?.content
    val freshness = arguments["freshness"]?.jsonPrimitive?.contentOrNull
    val count = arguments["count"]?.jsonPrimitive?.intOrNull ?: 20
    val safesearch =
        arguments["safesearch"]?.jsonPrimitive?.contentOrNull ?: "moderate"

    if (query.isNullOrBlank()) {
        "Error: No news query provided."
    } else {
        searchClients.searchBraveNews(query, freshness, count, safesearch)
    }
}

internal val exaSearchTool = ChatTool(
    name = "exa_search",
    description = "Search the web with Exa, a semantic search engine, and get the most relevant passages (or the page text) of each result. Works well with natural-language queries that describe the page you want, e.g. 'blog post comparing SQLite and DuckDB for analytics'. Use for research, technical questions, papers, company or people lookups, and recent news (category 'news' plus a start date).",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("query") {
                put("type", "string")
                put(
                    "description",
                    "What to search for. A descriptive sentence usually works better than keywords."
                )
            }
            putJsonObject("num_results") {
                put("type", "integer")
                put("description", "Number of results, 1-25. Default 5.")
            }
            putJsonObject("search_type") {
                put("type", "string")
                put("enum", buildJsonArray {
                    add("auto")
                    add("fast")
                    add("deep")
                })
                put(
                    "description",
                    "'auto' (default) balances quality and speed. 'fast' for quick lookups. 'deep' for thorough multi-step research; slower and more expensive."
                )
            }
            putJsonObject("category") {
                put("type", "string")
                put("enum", buildJsonArray {
                    add("news")
                    add("publication")
                    add("company")
                    add("people")
                    add("personal site")
                    add("financial report")
                })
                put(
                    "description",
                    "Optional. Restrict results to one kind of page. 'company' and 'people' do not support date filters or exclude_domains."
                )
            }
            putJsonObject("contents") {
                put("type", "string")
                put("enum", buildJsonArray {
                    add("highlights")
                    add("text")
                })
                put(
                    "description",
                    "'highlights' (default) returns the passages most relevant to the query. 'text' returns the page text from the top, for reading a page in full."
                )
            }
            putJsonObject("max_characters") {
                put("type", "integer")
                put(
                    "description",
                    "Characters of content per result, 500-10000. Default 2000 for highlights, 5000 for text."
                )
            }
            putJsonObject("start_published_date") {
                put("type", "string")
                put(
                    "description",
                    "Optional. Only pages published on or after this date, YYYY-MM-DD."
                )
            }
            putJsonObject("end_published_date") {
                put("type", "string")
                put(
                    "description",
                    "Optional. Only pages published on or before this date, YYYY-MM-DD."
                )
            }
            putJsonObject("include_domains") {
                put("type", "array")
                putJsonObject("items") { put("type", "string") }
                put(
                    "description",
                    "Optional. Only return results from these domains, e.g. [\"arxiv.org\", \"github.com\"]."
                )
            }
            putJsonObject("exclude_domains") {
                put("type", "array")
                putJsonObject("items") { put("type", "string") }
                put("description", "Optional. Never return results from these domains.")
            }
        }
        putJsonArray("required") { add(JsonPrimitive("query")) }
    },
    failure = { "Error: Failed to search with Exa – ${it.message}" },
) { arguments ->
    val query = arguments["query"]?.jsonPrimitive?.contentOrNull
    fun string(name: String) =
        arguments[name]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    fun domains(name: String) = (arguments[name] as? JsonArray)
        ?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
        ?.takeIf { it.isNotEmpty() }

    if (query.isNullOrBlank()) {
        "Error: No search query provided."
    } else {
        searchClients.searchExa(
            query = query,
            numResults = arguments["num_results"]?.jsonPrimitive?.intOrNull ?: 5,
            searchType = string("search_type"),
            category = string("category"),
            fullText = string("contents") == "text",
            maxCharacters = arguments["max_characters"]?.jsonPrimitive?.intOrNull,
            startPublished = string("start_published_date"),
            endPublished = string("end_published_date"),
            includeDomains = domains("include_domains"),
            excludeDomains = domains("exclude_domains")
        )
    }
}

internal val findNearbyPlacesTool = ChatTool(
    name = "find_nearby_places",
    description = "Finds businesses, landmarks, and points of interest using Brave Place Search. You can search near the user's current coordinates (use get_location first) OR by a location name (e.g., 'missoula mt united states', 'tokyo japan'). Use this for any geographic place lookup: restaurants, hotels, landmarks, etc. Prefer this over brave_search when the query is about finding physical places. For US locations use format: 'city state country' (e.g., 'missoula mt united states'). For non-US: 'city country' (e.g., 'tokyo japan').",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("query") {
                put("type", "string")
                put(
                    "description",
                    "What to look for (e.g., 'coffee shops', 'hospital', 'mcdonalds'). Omit for general area exploration."
                )
            }
            putJsonObject("location") {
                put("type", "string")
                put(
                    "description",
                    "Location name as a geographic anchor. US: 'city state country' (e.g., 'missoula mt united states'). Non-US: 'city country' (e.g., 'tokyo japan'). Case-insensitive, no commas needed. Use this when you don't have coordinates."
                )
            }
            putJsonObject("latitude") {
                put("type", "number")
                put(
                    "description",
                    "Latitude of the search center. Use instead of 'location' when you have coordinates (e.g., from get_location)."
                )
            }
            putJsonObject("longitude") {
                put("type", "number")
                put(
                    "description",
                    "Longitude of the search center. Use instead of 'location' when you have coordinates (e.g., from get_location)."
                )
            }
            putJsonObject("radius") {
                put("type", "integer")
                put(
                    "description",
                    "Search radius in meters. Default is 5000. Under 20000 is best for 'near me' queries. Only used with coordinates."
                )
            }
        }
        putJsonArray("required") {
            add(JsonPrimitive("query"))
        }
    },
    failure = { "Error finding nearby places: ${it.message}" },
) { arguments ->
    val query = arguments["query"]?.jsonPrimitive?.contentOrNull ?: ""
    val location = arguments["location"]?.jsonPrimitive?.contentOrNull
    val latitude = arguments["latitude"]?.jsonPrimitive?.doubleOrNull
    val longitude = arguments["longitude"]?.jsonPrimitive?.doubleOrNull
    val radius = arguments["radius"]?.jsonPrimitive?.intOrNull ?: 5000

    if (location.isNullOrBlank() && (latitude == null || longitude == null)) {
        "Error: Provide either a 'location' name or 'latitude'/'longitude' coordinates."
    } else {
        searchClients.searchNearbyPlaces(query, latitude, longitude, radius, location)
    }
}
