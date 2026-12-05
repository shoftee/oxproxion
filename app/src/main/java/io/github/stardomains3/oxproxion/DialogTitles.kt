package io.github.stardomains3.oxproxion

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan

/**
 * Dialog title with a short note on a second, smaller line. For single-choice
 * dialogs, which cannot show a message alongside their list.
 */
internal fun dialogTitleWithNote(title: String, note: String): CharSequence =
    SpannableStringBuilder(title)
        .append('\n')
        .append(note, RelativeSizeSpan(0.6f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
