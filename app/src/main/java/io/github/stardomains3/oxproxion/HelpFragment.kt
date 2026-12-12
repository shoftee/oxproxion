package io.github.stardomains3.oxproxion

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.Spannable
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.URLSpan
import android.text.util.Linkify
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.fragment.app.Fragment
import com.google.android.material.appbar.MaterialToolbar
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.Markwon
import io.noties.markwon.core.MarkwonTheme
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.html.HtmlPlugin
import io.noties.markwon.image.coil.CoilImagesPlugin
import io.noties.markwon.linkify.LinkifyPlugin
import androidx.core.net.toUri

class HelpFragment : Fragment(R.layout.fragment_help) {
    private lateinit var folderPickerLauncher: ActivityResultLauncher<Uri?>
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        folderPickerLauncher = registerForActivityResult(
            ActivityResultContracts.OpenDocumentTree()
        ) { uri ->
            if (uri != null) {
                val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                requireContext().contentResolver.takePersistableUriPermission(uri, takeFlags)
                SharedPreferencesHelper(requireContext()).saveSafFolderUri(uri.toString())
                Toast.makeText(requireContext(), "Folder updated! Tools should now work.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()

        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener {
            parentFragmentManager.popBackStack()
        }
        val helpContentTextView = view.findViewById<TextView>(R.id.helpContentTextView)
        val sharedPreferencesHelper = SharedPreferencesHelper(requireContext())
        val selectedFontName = sharedPreferencesHelper.getSelectedFont()
        val typeface = try {
            when (selectedFontName) {
                "system_default" -> Typeface.DEFAULT
                "atkinsonhyperlegiblemono_regular" -> ResourcesCompat.getFont(requireContext(), R.font.atkinsonhyperlegiblemono_regular)
                "atkinsonhyperlegiblenext_regular" -> ResourcesCompat.getFont(requireContext(), R.font.atkinsonhyperlegiblenext_regular)
                "alansans_regular" -> ResourcesCompat.getFont(requireContext(), R.font.alansans_regular)
                "notoserif_regular" -> ResourcesCompat.getFont(requireContext(), R.font.notoserif_regular)
                "alexandria_regular" -> ResourcesCompat.getFont(requireContext(), R.font.alexandria_regular)
                "aronesans_regular" -> ResourcesCompat.getFont(requireContext(), R.font.aronesans_regular)
                "funneldisplay_regular" -> ResourcesCompat.getFont(requireContext(), R.font.funneldisplay_regular)
                "geologica_light" -> ResourcesCompat.getFont(requireContext(), R.font.geologica_light)
                "googlesansflex_regular" -> ResourcesCompat.getFont(requireContext(), R.font.googlesansflex_regular)
                "instrumentsans_regular" -> ResourcesCompat.getFont(requireContext(), R.font.instrumentsans_regular)
                "lexend_regular" -> ResourcesCompat.getFont(requireContext(), R.font.lexend_regular)
                "merriweather_24pt_regular" -> ResourcesCompat.getFont(requireContext(), R.font.merriweather_24pt_regular)
                "merriweathersans_light" -> ResourcesCompat.getFont(requireContext(), R.font.merriweathersans_light)
                "mplus2_regular" -> ResourcesCompat.getFont(requireContext(), R.font.mplus2_regular)
                "nokora_regular" -> ResourcesCompat.getFont(requireContext(), R.font.nokora_regular)
                "notosans_regular" -> ResourcesCompat.getFont(requireContext(), R.font.notosans_regular)
                "opensans_regular" -> ResourcesCompat.getFont(requireContext(), R.font.opensans_regular)
                "outfit_regular" -> ResourcesCompat.getFont(requireContext(), R.font.outfit_regular)
                "poppins_regular" -> ResourcesCompat.getFont(requireContext(), R.font.poppins_regular)
                "readexpro_regular" -> ResourcesCompat.getFont(requireContext(), R.font.readexpro_regular)
                "roboto_regular" -> ResourcesCompat.getFont(requireContext(), R.font.roboto_regular)
                "robotoserif_regular" -> ResourcesCompat.getFont(requireContext(), R.font.robotoserif_regular)
                "sourceserif4_regular" -> ResourcesCompat.getFont(requireContext(), R.font.sourceserif4_regular)
                "tasaorbiter_regular" -> ResourcesCompat.getFont(requireContext(), R.font.tasaorbiter_regular)
                "ubuntusans_regular" -> ResourcesCompat.getFont(requireContext(), R.font.ubuntusans_regular)
                "vendsans_regular" -> ResourcesCompat.getFont(requireContext(), R.font.vendsans_regular)
                else -> ResourcesCompat.getFont(requireContext(), R.font.geologica_light)
            }
        } catch (e: Exception) {
            Typeface.DEFAULT  // Fallback
        }
        val versionName = getAppVersionName(requireContext())
        helpContentTextView.typeface = typeface
        val markwon = Markwon.builder(requireContext())
            .usePlugin(HtmlPlugin.create())
            .usePlugin(LinkifyPlugin.create(Linkify.WEB_URLS or Linkify.EMAIL_ADDRESSES))
            .usePlugin(StrikethroughPlugin.create())
            .usePlugin(CoilImagesPlugin.create(requireContext()))
            .usePlugin(TablePlugin.create(requireContext()))
            .usePlugin(object : AbstractMarkwonPlugin() {
                override fun configureTheme(builder: MarkwonTheme.Builder) {
                    builder
                        .codeTextColor(Color.LTGRAY)
                        .codeBackgroundColor(requireContext().getColor(R.color.code_background))
                        .codeBlockBackgroundColor(requireContext().getColor(R.color.code_background))
                        .blockQuoteColor(requireContext().getColor(R.color.block_quote_bar))
                        .isLinkUnderlined(true)
                }
            })
            .usePlugin(object : AbstractMarkwonPlugin() {
                override fun afterSetText(textView: TextView) {
                    val spannable = textView.text as? Spannable ?: return
                    val spans = spannable.getSpans(0, spannable.length, ClickableSpan::class.java)
                    for (span in spans) {
                        val start = spannable.getSpanStart(span)
                        val end = spannable.getSpanEnd(span)
                        val text = spannable.subSequence(start, end).toString()
                        if (text.contains("re-select")) {
                            spannable.removeSpan(span)
                            spannable.setSpan(object : ClickableSpan() {
                                override fun onClick(widget: View) {
                                    val downloadsUri =
                                        "content://com.android.externalstorage.documents/document/primary%3ADownload".toUri()

                                    folderPickerLauncher.launch(downloadsUri)
                                }
                            }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                    }
                }
            })
            .build()


        val markdownContent = """
            # oxproxion Help

            **Version $versionName**

            oxproxion is a chat app for language models served on your network by llama.cpp, or by a server that answers like it.

            ---

            ## Getting started

            1.  Enter the server's address in **Settings > Network & API > LAN Settings**. An API key is optional.
            2.  Tap the model name at the top of a chat, open the menu and choose **Browse LAN models**. Tap a model to add it to your list.
            3.  Pick the model and send a message.

            ---

            ## Chat screen

            ### Messages
            *   **Copy**: long-press copies the raw Markdown.
            *   **Speak** (replies): reads the reply aloud, up to 3900 characters. Long-press saves the speech as a WAV file in Downloads.
            *   **Save as file** (replies): saves the reply to Downloads under a name and extension you choose.
            *   **Edit** (your messages): puts the text back in the input. The message and everything after it are removed.
            *   **Resend** (your messages): asks for a new reply. Everything after the message is removed.
            *   **Delete** (your messages): removes the message and everything after it.

            ### Input
            *   **Send**: long-press jumps to the latest message. While a reply is coming, the button stops it.
            *   **Attach** (paperclip): text files, and for vision models a photo, an image from the gallery (up to 12 MB) or a page of a PDF. Tap an attached file in the same menu to remove it.
            *   **Extended dock** (Settings > General Chat Settings) adds a second row:
                *   **Paste**: long-press pastes and sends.
                *   **Speech input**: opens the device's speech recogniser. It is replaced by **Clear** once there is text.
                *   **Clear**: long-press copies the text first.

            ### Top bar
            *   **Back arrow**: the chat list.
            *   **Model name**: the model list.
            *   **Sliders**: this chat's settings: system prompt, reasoning, tools, streaming, conversation mode and how many past messages are sent. Each chat keeps its own; new chats start from **Settings > New Chat Defaults**.
            *   **Menu**:
                *   copy the chat (plain or Markdown), save it as HTML, or print it
                *   **Correct typed text**: fixes the spelling and grammar of what is in the input
                *   start or stop the WireGuard tunnel, when one is set
                *   Settings

            ---

            ## Chat list

            Chats are kept automatically; images are not. A title is written after the first reply.
            *   **Row menu**: pin, rename, archive or delete.
            *   **Delete several**: long-press a chat, or choose **Select chats** in the menu.
            *   **Menu**:
                *   archived chats
                *   chats started by the digital assistant
                *   import and export

            Imports never overwrite: imported chats are added even when a title already exists. Export before uninstalling, or the chats are lost.

            ---

            ## Models

            *   Tap a model to use it in the open chat. Models that accept images are marked **Vision**.
            *   **+** adds a model by hand.
            *   Both the model list and the LAN models screen show which models the server has loaded; the eject button unloads one.

            ---

            ## Prompts

            *   **System prompts** are chosen in a chat's settings: tap one to use it in that chat. To look at or edit them without changing a chat, use **Settings > AI Behavior > System Prompts**, where a tap opens the prompt.
            *   Each prompt's menu edits or deletes it; the default prompt can only be edited. Add, reorder by dragging, import and export in either place. A prompt left empty sends none, for models that do not accept one.
            *   **Variables**: in your messages and system prompts, `{{oxdate}}` (yyyy-MM-dd), `{{oxtime}}` (HH:mm:ss), `{{oxdatetime}}` (ISO) and `{{oxhdt}}` (for reading) are replaced with the current date and time when sent.

            ---

            ## Tools

            Turn tools on in a chat's settings. **Settings > AI Behavior > Manage AI Tools** chooses which ones the model may call, and **Approve Tool Calls Before Running** asks before each call. Search tools appear once their API key is set (Settings > Network & API). Tools add to the prompt size, and many models use them poorly.

            The file tools work in the **Download/oxproxion** folder. If they fail, [re-select the folder](action://reselect-folder).

            ---

            ## Other

            *   **Utility model** (Settings > AI Behavior): the model for chat titles, Correct typed text and **Fix with oxproxion**, the text-selection action in other apps. By default it is the chat's own model.
            *   **Sharing**: share text from any app to start a chat with it. Pick the system prompt, then send it or edit it first.
            *   **Digital assistant**: when oxproxion is the device's assistant app, each use starts a new chat (Settings > Digital Assistant).
            *   **Notifications**: when a reply arrives while the app is in the background. The buttons are set in Settings > Notifications. The "Connectivity Service Channel" notification can be hidden in Android's notification settings for the app.
            *   **Background replies**: set battery usage to Unrestricted (Settings > Permissions) so replies finish while the app is in the background. Swipe the app away in Recents to stop it.
            *   **Security**: chats are stored unencrypted on the device. With a plain http endpoint, chats cross your network unencrypted; use https to avoid that.
            *   The app has no trackers, analytics or ads, and is provided as is, without warranty, under the Apache License 2.0.
            *   Source: [github.com/stardomains3/oxproxion](https://github.com/stardomains3/oxproxion)

            ---
            
            *   **Third-Party Licenses**: 
            
            [Tap here to view](oxproxion://licenses)
            
            highlight.js v11.10.0 (BSD 3-Clause License)

            Copyright (c) 2006, Ivan Sagalaev.
            All rights reserved.
            
            BSD 3-Clause License

            Copyright (c) 2006, Ivan Sagalaev.
            All rights reserved.

            Redistribution and use in source and binary forms, with or without
            modification, are permitted provided that the following conditions are met:

            * Redistributions of source code must retain the above copyright notice, this
              list of conditions and the following disclaimer.

            * Redistributions in binary form must reproduce the above copyright notice,
              this list of conditions and the following disclaimer in the documentation
              and/or other materials provided with the distribution.

            * Neither the name of the copyright holder nor the names of its
              contributors may be used to endorse or promote products derived from
              this software without specific prior written permission.

            THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
            AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
            IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
            DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE
            FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
            DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
            SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
            CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
            OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
            OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
            
            KaTeX: v0.16.33 (MIT License)

            The MIT License (MIT)

            Copyright (c) 2013-2020 Khan Academy and other contributors

            Permission is hereby granted, free of charge, to any person obtaining a copy
            of this software and associated documentation files (the "Software"), to deal
            in the Software without restriction, including without limitation the rights
            to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
            copies of the Software, and to permit persons to whom the Software is
            furnished to do so, subject to the following conditions:

            The above copyright notice and this permission notice shall be included in all
            copies or substantial portions of the Software.

            THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
            IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
            FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
            AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
            LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
            OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
            SOFTWARE.
            
            
            
        """.trimIndent()

        markwon.setMarkdown(helpContentTextView, markdownContent)
        helpContentTextView.movementMethod = LinkMovementMethod.getInstance()
        // Custom handler for licenses link
        val spannable = helpContentTextView.text as? Spannable ?: return
        val urlSpans: Array<URLSpan> = spannable.getSpans(0, spannable.length, URLSpan::class.java)

        for (urlSpan in urlSpans) {
            if (urlSpan.url == "oxproxion://licenses") {
                val start = spannable.getSpanStart(urlSpan)
                val end = spannable.getSpanEnd(urlSpan)
                val flags = spannable.getSpanFlags(urlSpan)
                spannable.removeSpan(urlSpan)

                val clickableSpan = object : ClickableSpan() {
                    override fun onClick(widget: View) {
                        parentFragmentManager.beginTransaction()
                            .hide(this@HelpFragment)  // Matches your pattern: hide current (HelpFragment)
                            .add(R.id.fragment_container, LicenseListFragment())
                            .addToBackStack(null)
                            .commit()
                    }

                    override fun updateDrawState(ds: TextPaint) {
                        super.updateDrawState(ds)
                        ds.color = ContextCompat.getColor(requireContext(), android.R.color.holo_blue_dark)
                        ds.isUnderlineText = true
                    }
                }
                spannable.setSpan(clickableSpan, start, end, flags)
            }
        }
        helpContentTextView.text = spannable
        helpContentTextView.isClickable = true

    }
    // Add this helper function (e.g., in your Activity/Fragment or a Utils class)
    private fun getAppVersionName(context: Context): String {
        return try {
            val packageManager = context.packageManager
            val packageInfo = packageManager.getPackageInfo(context.packageName, 0)
            packageInfo.versionName ?: "Unknown"
        } catch (e: Exception) {
            "Unknown"
        }
    }

}