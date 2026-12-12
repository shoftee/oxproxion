package io.github.stardomains3.oxproxion

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatReplyTest {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    /** Feeds a transcript line by line; returns the reply and what each line was reported as. */
    private fun read(transcript: String): Pair<ChatReply, List<StreamStep>> {
        val accumulator = ChatStreamAccumulator(json)
        val steps = transcript.trimIndent().lines().map(accumulator::accept)
        var id = 0
        return accumulator.reply { "call_new_${++id}" } to steps
    }

    private fun reply(transcript: String) = read(transcript).first

    @Test
    fun `only data lines carry a payload and DONE is not one`() {
        assertEquals("{\"a\":1}", sseData("data: {\"a\":1}"))
        assertEquals("{\"a\":1}", sseData("data:{\"a\":1}  "))
        assertNull(sseData("data: [DONE]"))
        assertNull(sseData(": OPENROUTER PROCESSING"))
        assertNull(sseData("event: message"))
        assertNull(sseData(""))
    }

    @Test
    fun `plain content is joined in order`() {
        val [reply, steps] = read(
            """
            : OPENROUTER PROCESSING

            data: {"id":"gen-1","provider":"OpenAI","model":"openai/gpt-5-mini","object":"chat.completion.chunk","created":1765500000,"choices":[{"index":0,"delta":{"role":"assistant","content":""},"finish_reason":null,"native_finish_reason":null,"logprobs":null}]}

            data: {"id":"gen-1","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"role":"assistant","content":"Hel"},"finish_reason":null}]}

            data: {"id":"gen-1","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"role":"assistant","content":"lo."},"finish_reason":null}]}

            data: {"id":"gen-1","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"role":"assistant","content":""},"finish_reason":"stop","native_finish_reason":"stop"}]}

            data: {"id":"gen-1","object":"chat.completion.chunk","choices":[],"usage":{"prompt_tokens":8,"completion_tokens":3,"total_tokens":11}}

            data: [DONE]
            """
        )
        assertEquals(ChatReply(content = "Hello.", reasoning = "", finishReason = "stop"), reply)
        assertEquals(
            listOf(StreamStep.FIRST_CONTENT, StreamStep.TEXT),
            steps.filter { it != StreamStep.NOTHING }
        )
        assertNull(reply.failure)
        assertFalse(reply.truncated)
    }

    @Test
    fun `reasoning in the reasoning field comes before the content`() {
        val [reply, steps] = read(
            """
            data: {"choices":[{"index":0,"delta":{"role":"assistant","content":"","reasoning":"The user "},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"content":"","reasoning":"greets me."},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"content":"Hi!","reasoning":null},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"content":""},"finish_reason":"stop"}]}
            data: [DONE]
            """
        )
        assertEquals("The user greets me.", reply.reasoning)
        assertEquals("Hi!", reply.content)
        assertEquals(
            listOf(StreamStep.TEXT, StreamStep.TEXT, StreamStep.FIRST_CONTENT, StreamStep.NOTHING, StreamStep.NOTHING),
            steps
        )
    }

    @Test
    fun `reasoning details are used alone once seen, text and summaries but not encrypted data`() {
        val reply = reply(
            """
            data: {"choices":[{"index":0,"delta":{"content":"","reasoning":"Plan: ","reasoning_details":[{"type":"reasoning.text","text":"Plan: ","format":"anthropic-claude-v1","index":0}]},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"content":"","reasoning":"answer.","reasoning_details":[{"type":"reasoning.text","text":"answer.","index":0}]},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"content":"","reasoning_details":[{"type":"reasoning.summary","summary":" Summed up.","index":1}]},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"content":"","reasoning_details":[{"type":"reasoning.encrypted","data":"c2VjcmV0","index":2}]},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"content":"","reasoning":"not repeated"},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"content":"42"},"finish_reason":"stop"}]}
            """
        )
        assertEquals("Plan: answer. Summed up.", reply.reasoning)
        assertEquals("42", reply.content)
    }

    @Test
    fun `reasoning_content is read as reasoning`() {
        val [reply, steps] = read(
            """
            data: {"id":"chatcmpl-1","object":"chat.completion.chunk","model":"qwen3","choices":[{"index":0,"delta":{"role":"assistant","content":null,"reasoning_content":"Let me "},"finish_reason":null}]}
            data: {"id":"chatcmpl-1","object":"chat.completion.chunk","model":"qwen3","choices":[{"index":0,"delta":{"reasoning_content":"think."},"finish_reason":null}]}
            data: {"id":"chatcmpl-1","object":"chat.completion.chunk","model":"qwen3","choices":[{"index":0,"delta":{"content":"Done"},"finish_reason":null}]}
            data: {"id":"chatcmpl-1","object":"chat.completion.chunk","model":"qwen3","choices":[{"index":0,"delta":{},"finish_reason":"stop"}],"timings":{"predicted_n":5}}
            data: [DONE]
            """
        )
        assertEquals("Let me think.", reply.reasoning)
        assertEquals("Done", reply.content)
        assertEquals(StreamStep.TEXT, steps[0])
        assertEquals(StreamStep.FIRST_CONTENT, steps[2])
    }

    @Test
    fun `a tool call split over several deltas is put back together`() {
        val reply = reply(
            """
            data: {"choices":[{"index":0,"delta":{"role":"assistant","content":null,"tool_calls":[{"index":0,"id":"call_abc","type":"function","function":{"name":"get_weather","arguments":""}}]},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"{\"ci"}}]},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"ty\":\"Zu"}}]},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"rich\"}"}}]},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{},"finish_reason":"tool_calls"}]}
            data: [DONE]
            """
        )
        assertEquals(
            listOf(ToolCall("call_abc", "function", FunctionCall("get_weather", "{\"city\":\"Zurich\"}"))),
            reply.toolCalls
        )
        assertEquals("", reply.content)
        assertEquals("tool_calls", reply.finishReason)
    }

    @Test
    fun `two parallel tool calls stay apart, and one without an id gets one`() {
        val reply = reply(
            """
            data: {"choices":[{"index":0,"delta":{"role":"assistant","tool_calls":[{"index":0,"id":"call_a","type":"function","function":{"name":"get_weather","arguments":""}}]},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"{\"city\":"}}]},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":1,"function":{"name":"get_time","arguments":""}}]},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\"Bern\"}"}},{"index":1,"function":{"arguments":"{}"}}]},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{},"finish_reason":"tool_calls"}]}
            """
        )
        assertEquals(
            listOf(
                ToolCall("call_a", "function", FunctionCall("get_weather", "{\"city\":\"Bern\"}")),
                ToolCall("call_new_1", "function", FunctionCall("get_time", "{}")),
            ),
            reply.toolCalls
        )
    }

    @Test
    fun `a chunk with content and a tool call delta keeps both`() {
        val [reply, steps] = read(
            """
            data: {"choices":[{"index":0,"delta":{"role":"assistant","content":"Checking. ","tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"get_time","arguments":"{"}}]},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"content":"One moment.","tool_calls":[{"index":0,"function":{"arguments":"}"}}]},"finish_reason":"tool_calls"}]}
            """
        )
        assertEquals("Checking. One moment.", reply.content)
        assertEquals(listOf(ToolCall("call_1", "function", FunctionCall("get_time", "{}"))), reply.toolCalls)
        assertEquals(listOf(StreamStep.FIRST_CONTENT, StreamStep.TEXT), steps)
    }

    @Test
    fun `an error object in the stream fails the reply and keeps what came before`() {
        val [reply, steps] = read(
            """
            data: {"choices":[{"index":0,"delta":{"content":"Partial "},"finish_reason":null}]}
            data: {"id":"gen-2","object":"chat.completion.chunk","provider":"openai","error":{"code":"server_error","message":"Provider disconnected unexpectedly"},"choices":[{"index":0,"delta":{"content":""},"finish_reason":"error"}]}
            data: {"choices":[{"index":0,"delta":{"content":"ignored"},"finish_reason":null}]}
            """
        )
        assertEquals(listOf(StreamStep.FIRST_CONTENT, StreamStep.FAILED, StreamStep.FAILED), steps)
        assertEquals("Partial ", reply.content)
        assertEquals("Code: server_error - Provider disconnected unexpectedly", reply.failure)
    }

    @Test
    fun `an error object with a numeric code or nothing in it still fails the reply`() {
        assertEquals(
            "Code: 502 - Upstream failed",
            reply("""data: {"error":{"code":502,"message":"Upstream failed"}}""").failure
        )
        assertEquals("Code: unknown - Mid-stream error", reply("""data: {"error":{}}""").failure)
    }

    @Test
    fun `annotations and images are collected once each`() {
        val reply = reply(
            """
            data: {"choices":[{"index":0,"delta":{"content":"Zurich is in Switzerland."},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"content":"","annotations":[{"type":"url_citation","url_citation":{"url":"https://example.org/zurich","title":"Zurich","content":"A city.","start_index":0,"end_index":6}}]},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"content":"","annotations":[{"type":"url_citation","url_citation":{"url":"https://example.org/ch","title":"","start_index":13,"end_index":24}}],"images":[{"type":"image_url","image_url":{"url":"data:image/png;base64,AAAA"}}]},"finish_reason":"stop"}]}
            data: [DONE]
            """
        )
        assertEquals(
            listOf("https://example.org/zurich", "https://example.org/ch"),
            reply.annotations.map { it.url_citation?.url }
        )
        assertEquals(listOf("data:image/png;base64,AAAA"), reply.imageUrls)
        assertEquals(
            "\n\n---\n**Citations:**\n\n[1] Zurich https://example.org/zurich\n\n[2] https://example.org/ch\n\n",
            formatCitations(reply.annotations)
        )
    }

    @Test
    fun `data after DONE is still read`() {
        val reply = reply(
            """
            data: {"choices":[{"index":0,"delta":{"content":"A"},"finish_reason":"stop"}]}
            data: [DONE]
            data: {"choices":[{"index":0,"delta":{"content":"B"},"finish_reason":null}]}
            """
        )
        assertEquals("AB", reply.content)
        assertEquals("stop", reply.finishReason)
    }

    @Test
    fun `a malformed line is skipped without losing what came before or after`() {
        val [reply, steps] = read(
            """
            data: {"choices":[{"index":0,"delta":{"content":"Before"},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"content":" lost
            data: not json at all
            data: {"choices":[{"index":0,"delta":"wrong type"}]}
            data: {"choices":[{"index":0,"delta":{"content":" and after"},"finish_reason":"stop"}]}
            """
        )
        assertEquals("Before and after", reply.content)
        assertEquals(
            listOf(StreamStep.FIRST_CONTENT, StreamStep.TEXT),
            steps.filter { it != StreamStep.NOTHING }
        )
        assertNull(reply.failure)
    }

    @Test
    fun `streamed audio is joined`() {
        val reply = reply(
            """
            data: {"choices":[{"index":0,"delta":{"audio":{"id":"a1","data":"SUQz"}},"finish_reason":null}]}
            data: {"choices":[{"index":0,"delta":{"audio":{"data":"BAAA","transcript":"la"}},"finish_reason":"stop"}]}
            """
        )
        assertEquals("SUQzBAAA", reply.audio)
    }

    @Test
    fun `finish reasons error and content_filter fail the reply and length marks it truncated`() {
        fun finished(reason: String) =
            reply("""data: {"choices":[{"index":0,"delta":{"content":"x"},"finish_reason":"$reason"}]}""")
        assertTrue(finished("error").failure!!.contains("encountered an error"))
        assertTrue(finished("content_filter").failure!!.contains("content policies"))
        assertNull(finished("length").failure)
        assertTrue(finished("length").truncated)
        assertNull(finished("something_new").failure)
    }

    private fun whole(body: String) = json.decodeFromString<ChatResponse>(body).toReply { "call_new" }

    @Test
    fun `a whole response becomes the same kind of reply`() {
        val reply = whole(
            """
            {"id":"gen-3","provider":"OpenAI","model":"openai/gpt-5-mini","object":"chat.completion","created":1765500000,
             "choices":[{"logprobs":null,"finish_reason":"tool_calls","native_finish_reason":"tool_calls","index":0,
               "message":{"role":"assistant","content":null,"refusal":null,"reasoning":"Need the time.",
                 "tool_calls":[{"id":"","type":"function","function":{"name":"get_time","arguments":"{}"}}],
                 "annotations":[{"type":"url_citation","url_citation":{"url":"https://example.org","title":"Example","start_index":0,"end_index":1}}],
                 "images":[{"type":"image_url","image_url":{"url":"data:image/png;base64,AAAA"}}]}}],
             "usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}}
            """
        )
        assertEquals("", reply.content)
        assertEquals("Need the time.", reply.reasoning)
        assertEquals(listOf(ToolCall("call_new", "function", FunctionCall("get_time", "{}"))), reply.toolCalls)
        assertEquals(1, reply.annotations.size)
        assertEquals(listOf("data:image/png;base64,AAAA"), reply.imageUrls)
        assertEquals("tool_calls", reply.finishReason)
        assertNull(reply.failure)
    }

    @Test
    fun `whole-response reasoning prefers details, then thinking, reasoning and reasoning_content`() {
        fun reasoningOf(fields: String) = whole(
            """{"model":"m","object":"chat.completion","choices":[{"index":0,"message":{"role":"assistant","content":"ok",$fields}}]}"""
        ).reasoning
        assertEquals(
            "a\nb",
            reasoningOf(
                """"reasoning":"r","reasoning_details":[{"type":"reasoning.text","text":"a"},{"type":"reasoning.encrypted","data":"x"},{"type":"reasoning.summary","summary":"b"}]"""
            )
        )
        assertEquals("t", reasoningOf(""""thinking":"t","reasoning":"r","reasoning_content":"c""""))
        assertEquals("r", reasoningOf(""""reasoning":"r","reasoning_content":"c""""))
        assertEquals("c", reasoningOf(""""reasoning_content":"c""""))
        assertEquals("r", reasoningOf(""""reasoning":"r","reasoning_details":[{"type":"reasoning.encrypted","data":"x"}]"""))
    }

    @Test
    fun `a whole response with an error in its choice or with no choice is not a usable reply`() {
        val failed = whole(
            """{"model":"m","object":"chat.completion","choices":[{"index":0,"finish_reason":"error","message":{"role":"assistant","content":""},"error":{"code":429,"message":"Rate limited"}}]}"""
        )
        assertEquals("(Code: 429): Rate limited", failed.failure)
        assertThrows(IllegalStateException::class.java) {
            whole("""{"model":"m","object":"chat.completion","choices":[]}""")
        }
    }

    @Test
    fun `tool call fragments merge by index`() {
        val calls = mutableListOf<ToolCall>()
        calls.merge(ToolCallChunk(index = 0, id = "call_1", type = "function", function = FunctionCallChunk("get_")))
        calls.merge(ToolCallChunk(index = 0, function = FunctionCallChunk("time", "{\"a\"")))
        calls.merge(ToolCallChunk(index = 1, id = "call_2", function = FunctionCallChunk("other")))
        calls.merge(ToolCallChunk(index = 0, function = FunctionCallChunk(arguments = ":1}")))
        calls.merge(ToolCallChunk(index = 1))
        assertEquals(
            listOf(
                ToolCall("call_1", "function", FunctionCall("get_time", "{\"a\":1}")),
                ToolCall("call_2", "function", FunctionCall("other", "")),
            ),
            calls
        )
    }

    @Test
    fun `a closing think tag is stripped only from the start`() {
        assertEquals("Answer", stripLeadingThinkClose("</think>\n\nAnswer"))
        assertEquals("Answer", stripLeadingThinkClose("  \n</think>Answer"))
        assertEquals("Answer </think> more", stripLeadingThinkClose("Answer </think> more"))
        assertEquals("a</think>b", stripLeadingThinkClose("</think>a</think>b"))
        assertEquals("", stripLeadingThinkClose(""))
        assertEquals("  Answer", stripLeadingThinkClose("  Answer"))
    }

    private val citation =
        Annotation("url_citation", UrlCitation("https://example.org", "Example", start_index = 0, end_index = 1))

    @Test
    fun `citations list only url citations, numbered by position`() {
        assertEquals("", formatCitations(null))
        assertEquals("", formatCitations(emptyList()))
        assertEquals(
            "\n\n---\n**Citations:**\n\n[2] Example https://example.org\n\n",
            formatCitations(listOf(Annotation("file_citation"), citation))
        )
    }

    @Test
    fun `the last message of a turn is never blank and carries no tool calls`() {
        val calls = listOf(ToolCall("call_1", "function", FunctionCall("get_time", "{}")))
        val empty = ChatReply(content = " ", reasoning = "why", toolCalls = calls)

        val last = empty.toMessage(showCitations = true, runTools = false, imageUri = "content://image")
        assertEquals(JsonPrimitive("No response received."), last.content)
        assertNull(last.toolCalls)
        assertEquals("why", last.reasoning)
        assertEquals("content://image", last.imageUri)
        assertEquals("assistant", last.role)

        val withCalls = empty.toMessage(showCitations = true, runTools = true, imageUri = null)
        assertEquals(JsonPrimitive(" "), withCalls.content)
        assertEquals(calls, withCalls.toolCalls)
    }

    @Test
    fun `citations are appended only when they are to be shown`() {
        val reply = ChatReply(content = "Text", reasoning = "", annotations = listOf(citation))
        assertEquals(
            JsonPrimitive("Text\n\n---\n**Citations:**\n\n[1] Example https://example.org\n\n"),
            reply.toMessage(showCitations = true, runTools = false, imageUri = null).content
        )
        assertEquals(
            JsonPrimitive("Text"),
            reply.toMessage(showCitations = false, runTools = false, imageUri = null).content
        )
    }
}
