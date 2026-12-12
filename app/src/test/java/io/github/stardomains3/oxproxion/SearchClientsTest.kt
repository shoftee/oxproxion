package io.github.stardomains3.oxproxion

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchClientsTest {

    private val brave = "https://api.search.brave.com/res/v1"

    @Test
    fun `llm context url carries every parameter in order`() {
        assertEquals(
            "$brave/llm/context?q=kotlin+2.5+%26+ktor&count=5&maximum_number_of_tokens=8192" +
                "&safesearch=off&freshness=pw&context_threshold_mode=strict&enable_source_metadata=true",
            SearchClients.braveLlmContextUrl("kotlin 2.5 & ktor", "pw", 5, 8192, "strict", "off")
        )
    }

    @Test
    fun `llm context url clamps counts and drops what it does not know`() {
        assertEquals(
            "$brave/llm/context?q=x&count=1&maximum_number_of_tokens=1024" +
                "&safesearch=moderate&enable_source_metadata=true",
            SearchClients.braveLlmContextUrl("x", null, 0, 10, "bogus", "bogus")
        )
        assertEquals(
            "$brave/llm/context?q=x&count=50&maximum_number_of_tokens=32768" +
                "&safesearch=strict&enable_source_metadata=true",
            SearchClients.braveLlmContextUrl("x", "  ", 99, 99999, "", "strict")
        )
    }

    @Test
    fun `freshness date range is url encoded`() {
        assertEquals(
            "$brave/news/search?q=x&count=10&safesearch=moderate" +
                "&freshness=2024-01-01to2024-02-01+%2B&extra_snippets=true",
            SearchClients.braveNewsUrl("x", "2024-01-01to2024-02-01 +", 10, "moderate")
        )
    }

    @Test
    fun `news url without freshness`() {
        assertEquals(
            "$brave/news/search?q=x&count=50&safesearch=moderate&extra_snippets=true",
            SearchClients.braveNewsUrl("x", null, 500, "Strict")
        )
    }

    @Test
    fun `place search prefers a named location over coordinates`() {
        assertEquals(
            "$brave/local/place_search?q=pizza&location=tokyo+japan&count=10&units=metric",
            SearchClients.bravePlaceSearchUrl("pizza", 1.0, 2.0, 500, "tokyo japan", "metric")
        )
    }

    @Test
    fun `place search falls back to coordinates and then to the bare query`() {
        assertEquals(
            "$brave/local/place_search?q=pizza&latitude=46.87&longitude=-113.99&radius=500" +
                "&count=10&units=imperial",
            SearchClients.bravePlaceSearchUrl("pizza", 46.87, -113.99, 500, " ", "imperial")
        )
        assertEquals(
            "$brave/local/place_search?q=pizza&count=10&units=metric",
            SearchClients.bravePlaceSearchUrl("pizza", 46.87, null, 500, null, "metric")
        )
    }

    @Test
    fun `only the three imperial countries get imperial units`() {
        for (country in listOf("US", "LR", "MM")) {
            assertEquals("imperial", SearchClients.placeSearchUnits(country))
        }
        for (country in listOf("GB", "DE", "us", "")) {
            assertEquals("metric", SearchClients.placeSearchUnits(country))
        }
    }

    @Test
    fun `freshness labels`() {
        assertEquals("Past Day", SearchClients.freshnessLabel("pd"))
        assertEquals("Past Week", SearchClients.freshnessLabel("pw"))
        assertEquals("Past Month", SearchClients.freshnessLabel("pm"))
        assertEquals("Past Year", SearchClients.freshnessLabel("py"))
        assertEquals(
            "Date Range: 2024-01-01to2024-02-01",
            SearchClients.freshnessLabel("2024-01-01to2024-02-01")
        )
    }

    private fun exaBody(
        numResults: Int = 5,
        searchType: String? = null,
        category: String? = null,
        fullText: Boolean = false,
        maxCharacters: Int? = null,
        startPublished: String? = null,
        endPublished: String? = null,
        includeDomains: List<String>? = null,
        excludeDomains: List<String>? = null
    ) = SearchClients.exaRequestBody(
        "q", numResults, searchType, category, fullText, maxCharacters,
        startPublished, endPublished, includeDomains, excludeDomains
    )

    @Test
    fun `exa body defaults to auto search with highlights`() {
        val body = exaBody(numResults = 100, searchType = "bogus")
        assertEquals(JsonPrimitive("q"), body["query"])
        assertEquals(25, body["numResults"]!!.jsonPrimitive.int)
        assertEquals(JsonPrimitive("auto"), body["type"])
        assertNull(body["category"])
        assertNull(body["startPublishedDate"])
        assertNull(body["includeDomains"])

        val contents = body["contents"]!!.jsonObject
        assertNull(contents["text"])
        val highlights = contents["highlights"]!!.jsonObject
        assertEquals(JsonPrimitive("q"), highlights["query"])
        assertEquals(2000, highlights["maxCharacters"]!!.jsonPrimitive.int)
    }

    @Test
    fun `exa full text uses its own default and clamps the character budget`() {
        fun textChars(maxCharacters: Int?) =
            exaBody(fullText = true, maxCharacters = maxCharacters)["contents"]!!
                .jsonObject["text"]!!.jsonObject["maxCharacters"]!!.jsonPrimitive.int

        assertEquals(5000, textChars(null))
        assertEquals(500, textChars(1))
        assertEquals(10000, textChars(50000))
        assertFalse("highlights" in exaBody(fullText = true)["contents"]!!.jsonObject)
    }

    @Test
    fun `exa plain dates become whole days and date-times pass through`() {
        val body = exaBody(
            searchType = "deep",
            startPublished = "2024-01-01",
            endPublished = "2024-01-31",
            excludeDomains = listOf("a.com")
        )
        assertEquals(JsonPrimitive("deep"), body["type"])
        assertEquals(JsonPrimitive("2024-01-01T00:00:00.000Z"), body["startPublishedDate"])
        assertEquals(JsonPrimitive("2024-01-31T23:59:59.999Z"), body["endPublishedDate"])
        assertEquals(JsonArray(listOf(JsonPrimitive("a.com"))), body["excludeDomains"])

        val exact = exaBody(startPublished = "2024-01-01T12:00:00Z", endPublished = " ")
        assertEquals(JsonPrimitive("2024-01-01T12:00:00Z"), exact["startPublishedDate"])
        assertNull(exact["endPublishedDate"])
    }

    @Test
    fun `exa company and people searches take no dates or excluded domains`() {
        for (category in listOf("company", "people")) {
            val body = exaBody(
                category = category,
                startPublished = "2024-01-01",
                endPublished = "2024-01-31",
                includeDomains = listOf("a.com"),
                excludeDomains = listOf("b.com")
            )
            assertEquals(JsonPrimitive(category), body["category"])
            assertNull(body["startPublishedDate"])
            assertNull(body["endPublishedDate"])
            assertNull(body["excludeDomains"])
            assertTrue("includeDomains" in body)
        }
    }
}
