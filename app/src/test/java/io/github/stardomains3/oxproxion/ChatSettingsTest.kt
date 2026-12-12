package io.github.stardomains3.oxproxion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatSettingsTest {

    private val settings = ChatSettings(
        systemMessage = SystemMessage(title = "Brief", prompt = "Be brief."),
        streaming = true,
        reasoning = false,
        conversationMode = false,
        tools = true,
        webSearch = false,
        chatMemoryCount = 12,
    )

    @Test
    fun `settings survive a round trip`() {
        assertEquals(settings, ChatSettings.decode(settings.encode()))
    }

    @Test
    fun `nothing stored decodes to null`() {
        assertNull(ChatSettings.decode(null))
    }

    @Test
    fun `corrupt text decodes to null instead of throwing`() {
        assertNull(ChatSettings.decode("{not json"))
        assertNull(ChatSettings.decode("{}"))
    }

    @Test
    fun `chat memory defaults to all messages when absent`() {
        val text = """{"systemMessage":{"title":"t","prompt":"p"},"streaming":true,"reasoning":true,""" +
                """"conversationMode":false,"tools":false,"webSearch":false}"""
        assertEquals(Int.MAX_VALUE, ChatSettings.decode(text)?.chatMemoryCount)
    }

    @Test
    fun `fields from a newer version are ignored`() {
        val text = settings.encode().dropLast(1) + ""","somethingNew":42}"""
        assertEquals(settings, ChatSettings.decode(text))
    }

    @Test
    fun `the expanded state of a system message is not stored`() {
        val expanded = settings.copy(systemMessage = settings.systemMessage.copy(isExpanded = true))
        assertEquals(false, ChatSettings.decode(expanded.encode())?.systemMessage?.isExpanded)
    }
}
