package io.github.stardomains3.oxproxion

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
