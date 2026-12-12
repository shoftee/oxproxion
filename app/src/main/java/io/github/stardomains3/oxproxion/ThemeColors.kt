package io.github.stardomains3.oxproxion

import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import androidx.core.content.ContextCompat

/** The theme's primary text colour, whether the attribute holds a colour or a colour state list. */
fun Context.resolveTextColorPrimary(): Int {
    val tv = TypedValue()
    theme.resolveAttribute(android.R.attr.textColorPrimary, tv, true)
    return when {
        tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT -> tv.data
        tv.resourceId != 0 -> ContextCompat.getColor(this, tv.resourceId)
        else -> Color.BLACK
    }
}
