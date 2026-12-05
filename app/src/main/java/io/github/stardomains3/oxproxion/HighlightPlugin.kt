package io.github.stardomains3.oxproxion

import android.text.style.BackgroundColorSpan
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.MarkwonVisitor
import org.commonmark.node.CustomNode
import org.commonmark.node.Nodes
import org.commonmark.parser.Parser
import org.commonmark.parser.delimiter.DelimiterProcessor
import org.commonmark.parser.delimiter.DelimiterRun

/**
 * Renders `==text==` with a background highlight.
 *
 * Replaces Markwon's simple-ext, which was compiled against commonmark 0.13 and throws
 * AbstractMethodError under the commonmark 0.30 this app forces.
 */
internal class HighlightPlugin(private val color: Int) : AbstractMarkwonPlugin() {

    override fun configureParser(builder: Parser.Builder) {
        builder.customDelimiterProcessor(HighlightDelimiterProcessor())
    }

    override fun configureVisitor(builder: MarkwonVisitor.Builder) {
        builder.on(Highlight::class.java) { visitor, node ->
            val start = visitor.length()
            visitor.visitChildren(node)
            visitor.setSpans(start, BackgroundColorSpan(color))
        }
    }
}

internal class Highlight : CustomNode()

private class HighlightDelimiterProcessor : DelimiterProcessor {
    override fun getOpeningCharacter() = '='
    override fun getClosingCharacter() = '='
    override fun getMinLength() = 2

    override fun process(openingRun: DelimiterRun, closingRun: DelimiterRun): Int {
        if (openingRun.length() < 2 || closingRun.length() < 2) return 0
        val opener = openingRun.opener
        val highlight = Highlight()
        for (node in Nodes.between(opener, closingRun.closer)) {
            highlight.appendChild(node)
        }
        opener.insertAfter(highlight)
        return 2
    }
}
