package io.github.stardomains3.oxproxion

import android.content.Intent
import java.util.UUID

/**
 * Marks intents this app builds for its own [MainActivity].
 *
 * MainActivity is exported (launcher, share target), so any app can start it with any
 * extras. The extras that make it act without the user (send a prompt, replace the chat)
 * are only honoured when the intent carries this process's token, which other apps cannot
 * know. [ShareActivity] runs in this process and adds it after the user confirms.
 */
object InternalIntents {
    private const val EXTRA_TOKEN = "internal_token"
    const val EXTRA_AUTOSEND = "autosend"
    const val EXTRA_INPUT_ONLY = "input_only"
    const val EXTRA_SHARED_TEXT = "shared_text"
    /** The system prompt picked in the share sheet, as JSON. */
    const val EXTRA_SYSTEM_MESSAGE = "system_message"

    /** Set on the notification's launch intent; only scrolls the chat, so it needs no token. */
    const val EXTRA_FROM_NOTIFICATION = "from_notification"

    private val token = UUID.randomUUID().toString()

    fun Intent.markInternal(): Intent = putExtra(EXTRA_TOKEN, token)

    /** Removes the privileged extras from an intent that did not come from this app. */
    fun Intent.dropForgedExtras() {
        if (getStringExtra(EXTRA_TOKEN) == token) return
        removeExtra(EXTRA_AUTOSEND)
        removeExtra(EXTRA_INPUT_ONLY)
        removeExtra(EXTRA_SHARED_TEXT)
        removeExtra(EXTRA_SYSTEM_MESSAGE)
    }
}
