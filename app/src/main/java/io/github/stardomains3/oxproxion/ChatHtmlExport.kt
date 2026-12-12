package io.github.stardomains3.oxproxion

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.util.Base64
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import ru.noties.jlatexmath.JLatexMathDrawable
import java.io.ByteArrayOutputStream

/** Builds the HTML used to print a chat and to save it as a standalone page. */
internal object ChatHtmlExport {
    fun markdownToHtmlFragment(markdown: String): String {
        // Core + TABLES EXTENSION (renders | Col | perfectly)
        val parser = Parser.builder()
            .extensions(listOf(TablesExtension.create()))  // Tables magic
            .build()

        val renderer = HtmlRenderer.builder()
            .extensions(listOf(TablesExtension.create()))  // Renderer too
            .build()

        val document = parser.parse(markdown)
        var html = renderer.render(document)

        // AUTO-LINK BARE URLs: "https://example.com" → <a>https://...</a>
        // Handles "[26] https://...", inline URLs, citations perfectly.
        // Skips already-linked <a>, code blocks, etc.
        html =
            html.replace(Regex("""(?<!["'=/])(?<!href=["'])https?://[^\s<>"'()]+(?<!["'=/])""")) { match ->
                "<a href=\"${match.value}\" target=\"_blank\">${match.value}</a>"
            }

        return html
    }

    private fun extractAndEmbedUserImages(content: JsonElement, resolver: ContentResolver): String {
        if (content !is JsonArray) return ""
        val imagesHtml = content.mapNotNull { item ->
            val imgObj = item as? JsonObject ?: return@mapNotNull null
            val type = imgObj["type"]?.jsonPrimitive?.content
            if (type != "image_url") return@mapNotNull null
            val urlObj = imgObj["image_url"]?.jsonObject ?: return@mapNotNull null
            val dataUrl = urlObj["url"]?.jsonPrimitive?.content ?: return@mapNotNull null
            if (!dataUrl.startsWith("data:image/")) return@mapNotNull null
            "<br><img src='$dataUrl' style='max-width: 100%; height: auto; border-radius: 6px; margin-top: 1em;'>"
        }.joinToString("")
        return imagesHtml
    }

    private fun embedGeneratedImage(imageUriStr: String, resolver: ContentResolver): String? {
        return try {
            resolver.openInputStream(imageUriStr.toUri())?.use { input ->
                val bitmap = BitmapFactory.decodeStream(input)
                bitmap?.let {
                    val baos = ByteArrayOutputStream()
                    it.compress(Bitmap.CompressFormat.PNG, 90, baos)
                    val base64 = Base64.encodeToString(
                        baos.toByteArray(),
                        Base64.NO_WRAP
                    )
                    "<br><img src='data:image/png;base64,$base64' style='max-width: 100%; height: auto; border-radius: 6px; margin-top: 1em;'>"
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Markdown → HTML, with LaTeX rendered as inline <img> data URLs.
     * Tokens are replaced AFTER the markdown→HTML conversion, so the parser
     * never touches the huge base64 tags.
     */
    private fun markdownToHtmlFragmentWithLatex(markdown: String): String {
        val prepared = LatexPreprocessor.prepare(markdown)
        var html = markdownToHtmlFragment(prepared.markdown)
        if (prepared.items.isEmpty()) return html

        for (item in prepared.items) {
            val imgHtml = renderLatexItemToHtml(item)
            // Fallback: escaped raw text ($x^2$), so a bad expression
            // never breaks the whole print job
            html = html.replace(item.token, imgHtml ?: escapeHtmlText(item.raw))
        }
        return html
    }

    private fun escapeHtmlText(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun renderLatexItemToHtml(item: LatexPreprocessor.Item): String? {
        return try {
            // Render at 2x, display at 1x -> crisp in print (raster supersampling)
            val displayTextPx = if (item.block) 18f else 16f
            val ss = 2f

            val drawable = JLatexMathDrawable.builder(
                LatexPreprocessor.normalizeLatex(item.latex.trim())
            )
                .textSize(displayTextPx * ss)
                .color(0xFF24292f.toInt())     // PRINT body color — NOT white!
                .background(Color.TRANSPARENT)
                .build()

            val w = drawable.intrinsicWidth.coerceAtLeast(1)
            val h = drawable.intrinsicHeight.coerceAtLeast(1)

            // Cap display width at ~700 CSS px (fits A4 print content width)
            val scale = if (w > 700f * ss) (700f * ss) / w else 1f
            val bmpW = (w * scale).toInt().coerceAtLeast(1)
            val bmpH = (h * scale).toInt().coerceAtLeast(1)

            val bmp = createBitmap(bmpW, bmpH)
            val canvas = Canvas(bmp)
            canvas.scale(scale, scale)
            drawable.setBounds(0, 0, w, h)
            drawable.draw(canvas)

            val baos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
            bmp.recycle()
            val b64 =
                Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

            val displayW = (bmpW / ss).toInt()
            if (item.block) {
                """<img src="data:image/png;base64,$b64" width="$displayW" style="display:block; margin:0.6em auto; height:auto;" alt="math" />"""
            } else {
                """<img src="data:image/png;base64,$b64" width="$displayW" style="vertical-align:middle; height:auto;" alt="math" />"""
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * The chat as an HTML fragment: a heading naming [currentModel], then every message that
     * has text or an image. Reads images through [resolver], so call it off the main thread.
     */
    fun buildChatHtml(
        chatMessages: List<FlexibleMessage>,
        currentModel: String,
        resolver: ContentResolver,
        getMessageText: (JsonElement) -> String,
    ): String {
        val messages = chatMessages.filter { message ->
            val contentText = getMessageText(message.content).trim()
            val hasText = contentText.isNotEmpty() && contentText != "working..."
            val hasImage = when (message.role) {
                "user" -> (message.content as? JsonArray)?.any {
                    it.jsonObject["type"]?.jsonPrimitive?.content == "image_url"
                } == true

                "assistant" -> !message.imageUri.isNullOrEmpty()
                else -> false
            }
            hasText || hasImage  // Text OR image messages
        }

        return buildString {
            append(
                """
            <h1 style="color: #24292f; font-size: 2em; font-weight: 600; border-bottom: 1px solid #eaecef; padding-bottom: .3em; margin: 0 0 1em 0;">Chat with $currentModel</h1>
            <div style="margin-top: 2em;"></div>
        """.trimIndent()
            )

            messages.forEachIndexed { index, message ->
                val rawText = getMessageText(message.content).trim()

                // 1. Apply the fix to the raw Markdown first
                // old val fixedText = ensureTableSpacing(rawText)
                val fixedText = rawText

                val contentHtml = markdownToHtmlFragmentWithLatex(fixedText)

                when (message.role) {
                    "user" -> {
                        append(
                            """
                        <div style="margin-bottom: 2em;">
                            <h3 style="color: #0366d6; margin-bottom: 0.5em;">User</h3>
                            <div style="background: #f6f8fa; padding: 0.05em 0.5em; border-radius: 6px; border-left: 4px solid #0366d6;">
                                $contentHtml
                            </div>
                            ${extractAndEmbedUserImages(message.content, resolver)}
                        </div>
                    """.trimIndent()
                        )
                    }

                    "assistant" -> {
                        val textDiv = if (rawText.isNotBlank()) {
                            """
                            <div style="background: #f6f8fa; padding: 1em; border-radius: 6px; border-left: 4px solid #28a745;">
                                $contentHtml
                            </div>
                        """.trimIndent()
                        } else ""
                        append(
                            """
                        <div style="margin-bottom: 2em;">
                            <h3 style="color: #28a745; margin-bottom: 0.5em;">Assistant</h3>
                            $textDiv
                            ${message.imageUri?.let { embedGeneratedImage(it, resolver) } ?: ""}
                        </div>
                    """.trimIndent())
                    }
                }

                if (index < messages.size - 1) {
                    append("<hr style='border: none; border-top: 1px solid #eaecef; margin: 2em 0;'>")
                }
            }
        }.replace(
            Regex("""<pre[^>]*>.*?</pre>""", RegexOption.DOT_MATCHES_ALL),
            "<div class=\"code-wrapper\">\$0</div>"
        )
    }

    fun buildFullPrintStyledHtml(innerHtml: String): String {
        val copyJs = """
<script>
(function() {
    'use strict';
    const wrappers = document.querySelectorAll('.code-wrapper');
    wrappers.forEach(wrapper => {
        const btn = document.createElement('button');
        btn.className = 'copy-btn';
        btn.textContent = 'Copy';
        btn.title = 'Copy code to clipboard';
        btn.addEventListener('click', e => {
            e.stopPropagation();
            const pre = wrapper.querySelector('pre');
            const text = pre.textContent || pre.innerText || '';
            if (!text) return;
            
            const copyFn = (text) => {
                if (navigator.clipboard && window.isSecureContext) {
                    navigator.clipboard.writeText(text).then(success).catch(() => fallback(text));
                } else {
                    fallback(text);
                }
            };
            
            const fallback = (text) => {
                const ta = document.createElement('textarea');
                ta.value = text;
                ta.style.position = 'fixed'; ta.style.left = '-9999px'; ta.style.top = '-9999px';
                document.body.appendChild(ta);
                ta.focus(); ta.select();
                const ok = document.execCommand('copy');
                document.body.removeChild(ta);
                ok ? success() : fail();
            };
            
            const success = () => {
                const orig = btn.textContent;
                btn.textContent = 'Copied!'; btn.style.background = '#28a745';
                setTimeout(() => { btn.textContent = orig; btn.style.background = ''; }, 2000);
            };
            const fail = () => {
                btn.textContent = 'Failed';
                setTimeout(() => { btn.textContent = 'Copy'; }, 2000);
            };
            
            copyFn(text);
        });
        wrapper.appendChild(btn);
    });
})();
</script>
""".trimIndent()
        return """
<!DOCTYPE html>
<html><head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>Chat History</title>
    <style>
        * { box-sizing: border-box; }
        body { 
            margin: 40px 20px;  
            padding: 0;         
            max-width: 100%;    
            font-family: -apple-system,BlinkMacSystemFont,"Segoe UI",Helvetica,Arial,sans-serif,"Apple Color Emoji","Segoe UI Emoji";
            font-size: 16px; line-height: 1.5; color: #24292f; background: white;
        }
        .markdown-body { font-size: 16px; line-height: 1.5; }
        
        /* TITLE: Underline only, no border (always) */
        h1 { 
            color: #24292f !important; font-size: 2em !important; font-weight: 600 !important; 
            text-decoration: underline !important;
            border-bottom: none !important;
            padding-bottom: .3em !important; margin: 0 0 1em 0 !important; 
        }
        
        /* LINKS: Blue. WRAP LONG URLs (break-all for citations/URLs on mobile/narrow screens) */
        a { 
            color: #0366d6; 
            text-decoration: none; 
            word-break: break-all !important;     /* Breaks long URLs at chars */
            overflow-wrap: break-word !important; /* Fallback for older browsers */
            hyphens: none !important;             /* Optional: hyphenate if possible */
        }
        a:hover, a:focus { text-decoration: underline; }
        
        strong { font-weight: 600; }
        pre, code { font-family: 'SFMono-Regular',Consolas,'Liberation Mono',Menlo,monospace; font-size: 14px; }
        code { background: #f6f8fa; border-radius: 6px; padding: .2em .4em; }
        pre { background: #f6f8fa; border-radius: 6px; padding: 16px; overflow: auto; margin: 1em 0; }
        .code-wrapper {
            position: relative !important;
            margin: 1em 0 !important;
        }
        .code-wrapper pre {
            margin: 0 !important;
            position: relative;
            z-index: 1;
        }
        .copy-btn {
    position: absolute !important;
    top: 8px !important;
    right: 8px !important;
    background: #333 !important;
    color: #fff !important;
    border: 1px solid #555 !important;
    padding: 6px 12px !important;
    border-radius: 4px !important;
    font-size: 12px !important;
    font-weight: bold !important;
    cursor: pointer !important;
    z-index: 10 !important;
    line-height: 1.2;
    box-shadow: 0 1px 3px rgba(0,0,0,0.2);
    transition: background 0.2s;
}
.copy-btn:hover {
    background: #444 !important;
}
.copy-btn:active {
    transform: scale(0.98);
}
        blockquote { border-left: 4px solid #dfe2e5; color: #6a737d; padding-left: 1em; margin: 1em 0; }
        table { border-collapse: collapse; width: 100%; margin: 1em 0; }
        th, td { border: 1px solid #d0d7de; padding: .75em; text-align: left; }
        th { background: #f6f8fa; font-weight: 600; }
        ul, ol { padding-left: 2em; margin: 1em 0; }
        img { max-width: 100%; height: auto; }
        del { color: #bd2c00; }
        input[type="checkbox"] { margin: 0 .25em 0 0; vertical-align: middle; }
        
        /* CHAT: Print look BAKED IN (always: no HR, spacers only after assistant, assistant plain text) */
        hr { display: none !important; }  /* No lines ever */
        
        /* Spacers: Tiny after user, 2em only after assistant */
        div[style*="margin-bottom: 2em"]:has(h3[style*="0366d6"]) {
            margin-bottom: 0.25em !important;  /* User → assistant: tight */
        }
        div[style*="margin-bottom: 2em"]:has(h3[style*="28a745"]) {
            margin-bottom: 2em !important;  /* Assistant → next: spacer only */
        }
        
        /* Assistant: Plain text (no bg/border/padding minimal) */
        h3[style*="28a745"] + div[style*="background: #f6f8fa"],
        h3[style*="28a745"] + div {
            background: none !important;
            background-color: transparent !important;
            border: none !important;
            border-left: none !important;
            border-left-color: transparent !important;
            padding: 0.25em 0.5em !important;
            border-radius: 0 !important;
            margin: 0 !important;
        }
        
        /* User: Unchanged (keeps bg/border) – no overrides */
        h3[style*="0366d6"] + div[style*="background: #f6f8fa"] { /* Keeps inline */ }
        
        /* PRINT: Just page tweaks (look is already print-perfect). Links wrap too */
        @media print {
            body { 
                margin: 0.5in 0.25in !important;  
                padding: 0 !important;
                max-width: none !important;
                font-size: 12pt !important; line-height: 1.5 !important;
            }
            h1 { page-break-after: avoid; }
            a { 
                text-decoration: underline !important; 
                color: #0366d6 !important; 
                word-break: break-all !important; 
                overflow-wrap: break-word !important; 
            }
            pre {
    white-space: pre-wrap !important;
    word-break: break-word !important;
    overflow-wrap: break-word !important;
    padding: 12px !important;
    font-size: 10pt !important;
    page-break-inside: avoid !important;
    margin-bottom: 1em !important;
}
.code-wrapper {
    position: static !important;
    overflow: visible !important;
    page-break-inside: avoid !important;
    margin: 1em 0 !important;
    width: 100% !important;
}
            .copy-btn {
                display: none !important;
            }
            @page { margin: 0.5in; }
        }
    </style>
</head><body>
    <div class="markdown-body">$innerHtml</div>
    $copyJs
</body></html>
    """.trimIndent()
    }
}
