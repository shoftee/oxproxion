package io.github.stardomains3.oxproxion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LatexPreprocessorTest {

    private fun latexOf(source: String) = LatexPreprocessor.prepare(source).items.map { it.latex.trim() }

    @Test
    fun `text without math is returned untouched`() {
        val source = "Plain *markdown* with a price of 5 dollars."
        val prepared = LatexPreprocessor.prepare(source)
        assertEquals(source, prepared.markdown)
        assertTrue(prepared.items.isEmpty())
    }

    @Test
    fun `inline dollar math is extracted and replaced by a token`() {
        val prepared = LatexPreprocessor.prepare("Energy is \$E = mc^2\$ here.")
        assertEquals(listOf("E = mc^2"), prepared.items.map { it.latex.trim() })
        assertFalse(prepared.items[0].block)
        assertFalse(prepared.markdown.contains("mc^2"))
        assertTrue(prepared.markdown.contains(prepared.items[0].token))
        assertTrue(prepared.markdown.startsWith("Energy is "))
    }

    @Test
    fun `double dollar math is a block`() {
        val prepared = LatexPreprocessor.prepare("Before\n\n\$\$\\int_0^1 x\\,dx\$\$\n\nAfter")
        assertEquals(1, prepared.items.size)
        assertTrue(prepared.items[0].block)
        assertEquals("\\int_0^1 x\\,dx", prepared.items[0].latex.trim())
    }

    @Test
    fun `bracket and paren delimiters are recognised`() {
        assertEquals(listOf("a+b"), latexOf("Inline \\(a+b\\) done."))
        val block = LatexPreprocessor.prepare("\\[x^2\\]")
        assertEquals(1, block.items.size)
        assertTrue(block.items[0].block)
    }

    @Test
    fun `math inside a fenced code block is left alone`() {
        val source = "```\nprice = \$5 + \$6\n```\n"
        val prepared = LatexPreprocessor.prepare(source)
        assertTrue(prepared.items.isEmpty())
        assertEquals(source, prepared.markdown)
    }

    @Test
    fun `math inside inline code is left alone`() {
        val prepared = LatexPreprocessor.prepare("Use `\$x\$` literally.")
        assertTrue(prepared.items.isEmpty())
    }

    @Test
    fun `an escaped dollar does not open math`() {
        val prepared = LatexPreprocessor.prepare("It costs \\\$5 and \\\$6.")
        assertTrue(prepared.items.isEmpty())
    }

    @Test
    fun `several formulas keep their order and distinct tokens`() {
        val prepared = LatexPreprocessor.prepare("\$a\$ then \$b\$ then \$c\$")
        assertEquals(listOf("a", "b", "c"), prepared.items.map { it.latex.trim() })
        assertEquals(3, prepared.items.map { it.token }.toSet().size)
    }

    @Test
    fun `normalizeLatex rewrites what JLaTeXMath cannot draw`() {
        assertEquals("\\iint_S", LatexPreprocessor.normalizeLatex("\\oiint_S"))
        assertEquals(
            "\\left(\\begin{matrix}1\\end{matrix}\\right)",
            LatexPreprocessor.normalizeLatex("\\begin{pmatrix}1\\end{pmatrix}")
        )
        assertEquals(
            "\\left[\\begin{matrix}1\\end{matrix}\\right]",
            LatexPreprocessor.normalizeLatex("\\begin{bmatrix}1\\end{bmatrix}")
        )
        assertEquals("x^2", LatexPreprocessor.normalizeLatex("x^2"))
    }
}
