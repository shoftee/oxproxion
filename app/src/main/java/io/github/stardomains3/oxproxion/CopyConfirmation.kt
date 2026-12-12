package io.github.stardomains3.oxproxion

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast

/**
 * Confirms a clipboard copy. Android 13+ (API 33) shows its own clipboard confirmation for
 * every copy, so an app toast there only duplicates it; show ours on older versions only.
 */
fun Context.toastCopied(message: String) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}

/** Puts [text] on the clipboard. [label] is what the system shows as its description. */
fun Context.copyToClipboard(label: String, text: CharSequence) {
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    // An action, not state: keep the call rather than the synthetic property.
    @Suppress("UsePropertyAccessSyntax")
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
