package io.github.stardomains3.oxproxion

import android.content.Context
import android.graphics.Color
import android.graphics.Color.luminance
import android.text.method.LinkMovementMethod
import android.text.util.Linkify
import android.util.TypedValue
import androidx.core.graphics.toColorInt
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.LinkResolverDef
import io.noties.markwon.Markwon
import io.noties.markwon.MarkwonConfiguration
import io.noties.markwon.SoftBreakAddsNewLinePlugin
import io.noties.markwon.core.MarkwonTheme
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.ext.tables.TableTheme
import io.noties.markwon.ext.tasklist.TaskListPlugin
import io.noties.markwon.html.HtmlPlugin
import io.noties.markwon.image.coil.CoilImagesPlugin
import io.noties.markwon.linkify.LinkifyPlugin
import io.noties.markwon.movement.MovementMethodPlugin
import io.noties.markwon.syntax.Prism4jThemeDarkula
import io.noties.markwon.syntax.SyntaxHighlightPlugin
import io.noties.prism4j.Prism4j

/** The Markdown renderer for chat messages, coloured for the theme of [context]. */
fun buildChatMarkwon(context: Context): Markwon {
    val prism4j = Prism4j(ExampleGrammarLocator())
    val theme = Prism4jThemeDarkula.create()
    val syntaxHighlightPlugin = SyntaxHighlightPlugin.create(prism4j, theme)
    // Replies sit on the screen background (no bubble).
    val aiBubble = TypedValue().also {
        context.theme.resolveAttribute(android.R.attr.colorBackground, it, true)
    }.data
    // Code keeps a solid dark background in both themes (the Darcula syntax colours need it).
    val codeBg = context.getColor(R.color.code_background)
    val quoteColor = context.getColor(R.color.block_quote_bar)
    // On a light background the near-black header and dark green highlight hid the dark text.
    val lightBubble = luminance(aiBubble) > 0.5f
    val tableHeaderColor = if (lightBubble) 0xFFE6E6E6.toInt() else 0xFF121314.toInt()
    val highlightColor = if (lightBubble) 0xFFA8DDBE.toInt() else TypedValue().also {
        context.theme.resolveAttribute(android.R.attr.textColorHighlight, it, true)
    }.data
    // TablePlugin takes its theme when it is created, so the theme comes first.
    val customTableTheme = TableTheme.buildWithDefaults(context)
        .tableBorderColor(Color.LTGRAY)
        .tableBorderWidth(2)
        .tableCellPadding(8)  // Increased for better readability
        .tableHeaderRowBackgroundColor(tableHeaderColor)
        .build()
    return Markwon.builder(context)
        .usePlugin(TablePlugin.create(customTableTheme))
        .usePlugin(HtmlPlugin.create())
        .usePlugin(LinkifyPlugin.create(Linkify.WEB_URLS or Linkify.EMAIL_ADDRESSES))
        .usePlugin(StrikethroughPlugin.create())
        .usePlugin(
            TaskListPlugin.create(
                "#007541".toColorInt(),
                "#007541".toColorInt(),
                "#F8F8F8".toColorInt()
            )
        )
        .usePlugin(syntaxHighlightPlugin)
        // Images AFTER table/syntax
        .usePlugin(CoilImagesPlugin.create(context))
        .usePlugin(MovementMethodPlugin.create(LinkMovementMethod.getInstance()))
        .usePlugin(object : AbstractMarkwonPlugin() {
            override fun configureConfiguration(builder: MarkwonConfiguration.Builder) {
                builder.linkResolver(LinkResolverDef())
            }
        })
        .usePlugin(object : AbstractMarkwonPlugin() {
            override fun configureTheme(builder: MarkwonTheme.Builder) {
                builder
                    .codeTextColor(Color.LTGRAY)
                    .codeBackgroundColor(codeBg)
                    .codeBlockBackgroundColor(codeBg)
                    .blockQuoteColor(quoteColor)
                    .isLinkUnderlined(true)
            }
        })
        .usePlugin(SoftBreakAddsNewLinePlugin.create())
        .usePlugin(HighlightPlugin(highlightColor))
        .build()
}
