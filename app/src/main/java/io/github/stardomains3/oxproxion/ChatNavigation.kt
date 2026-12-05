package io.github.stardomains3.oxproxion

import android.os.Bundle
import androidx.fragment.app.FragmentManager

/**
 * Navigation between the two main screens. The chat list is the root of the back stack
 * and the chat sits on top of it, so Back in a chat leads to the list.
 */
object ChatNavigation {
    const val TAG_CHAT_LIST = "ChatList"
    const val TAG_CHAT = "ChatFragment"
    const val BACK_STACK_CHAT = "chat"
    /** Set on the chat opened while the app starts, so it appears without sliding in. */
    const val ARG_COLD_START = "cold_start"
}

/**
 * Shows the chat screen for whatever chat the view model holds. If a chat screen is
 * already open, everything above it (settings and so on) is closed instead.
 */
fun FragmentManager.openChat(args: Bundle? = null) {
    if (findFragmentByTag(ChatNavigation.TAG_CHAT) != null) {
        popBackStack(ChatNavigation.BACK_STACK_CHAT, 0)
        return
    }
    // Opened from the list side (for example list -> settings): close those screens first.
    // Done immediately: queued together with the transaction below, the list's
    // show-then-hide collapses and its view is left faded out.
    if (backStackEntryCount > 0) {
        popBackStackImmediate(getBackStackEntryAt(0).id, FragmentManager.POP_BACK_STACK_INCLUSIVE)
    }
    val list = findFragmentByTag(ChatNavigation.TAG_CHAT_LIST)
    beginTransaction()
        .setReorderingAllowed(true)
        .apply { if (list != null) hide(list) }
        .add(R.id.fragment_container, ChatFragment().apply { arguments = args }, ChatNavigation.TAG_CHAT)
        .addToBackStack(ChatNavigation.BACK_STACK_CHAT)
        .commit()
}

/** Leaves the chat (and anything above it) for the chat list. */
fun FragmentManager.showChatList() {
    popBackStack(ChatNavigation.BACK_STACK_CHAT, FragmentManager.POP_BACK_STACK_INCLUSIVE)
}
