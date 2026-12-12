package io.github.stardomains3.oxproxion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatHtmlExportTest {

    @Test
    fun `markdown is rendered to html`() {
        assertEquals(
            "<p><strong>bold</strong> and <code>code</code></p>\n",
            ChatHtmlExport.markdownToHtmlFragment("**bold** and `code`")
        )
    }

    @Test
    fun `tables are rendered`() {
        val html = ChatHtmlExport.markdownToHtmlFragment("| A | B |\n|---|---|\n| 1 | 2 |")
        assertTrue(html, html.contains("<table>"))
        assertTrue(html, html.contains("<th>A</th>"))
        assertTrue(html, html.contains("<td>2</td>"))
    }

    @Test
    fun `bare urls become links`() {
        assertEquals(
            "<p>[26] <a href=\"https://example.com/a?b=1\" target=\"_blank\">https://example.com/a?b=1</a></p>\n",
            ChatHtmlExport.markdownToHtmlFragment("[26] https://example.com/a?b=1")
        )
    }

    @Test
    fun `markdown links are not linked twice`() {
        val html = ChatHtmlExport.markdownToHtmlFragment("[site](https://example.com/page)")
        assertEquals("<p><a href=\"https://example.com/page\">site</a></p>\n", html)
    }

    @Test
    fun `full page wraps the chat and brings the copy script`() {
        val page = ChatHtmlExport.buildFullPrintStyledHtml("<p>INNER</p>")
        assertTrue(page.startsWith("<!DOCTYPE html>\n<html><head>"))
        assertTrue(page.endsWith("</body></html>"))
        assertTrue(page.contains("    <div class=\"markdown-body\"><p>INNER</p></div>\n"))
        assertTrue(page.contains("<title>Chat History</title>"))
        assertTrue(page.contains("document.querySelectorAll('.code-wrapper')"))
        assertFalse(page.contains("\$innerHtml"))
        assertFalse(page.contains("\$copyJs"))
    }
}
