package io.github.stardomains3.oxproxion

import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.floatingactionbutton.FloatingActionButton

/**
 * Edge-to-edge insets for a full-screen fragment root (replaces android:fitsSystemWindows).
 *
 * The root is padded for the status bar, display cutout and side navigation bar. At the
 * bottom, [scrollingContent] is allowed to scroll underneath the navigation bar: it gets the
 * inset as bottom padding with clipToPadding off, so the last item still scrolls clear of it,
 * and floating action buttons are lifted by the same amount. With no scrolling content the
 * root is padded for the navigation bar instead. The keyboard (IME) always pads the root, so
 * focused fields stay visible.
 *
 * Like fitsSystemWindows, the root's own padding is replaced by the insets, not added to.
 * By default the first RecyclerView/ScrollView in the hierarchy is used as scrolling content.
 */
fun View.applyEdgeToEdgeInsets(scrollingContent: View? = findScrollingContent()) {
    val root = this
    val contentBottom = scrollingContent?.paddingBottom ?: 0
    (scrollingContent as? ViewGroup)?.clipToPadding = false
    val fabs = if (scrollingContent != null) findFabs() else emptyList()
    val fabMargins = fabs.map { (it.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin }

    ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
        // Part of the navigation bar that the scrolling content draws behind (none while
        // the keyboard is up, because the root is then padded by the keyboard height).
        val behind = if (scrollingContent != null) (bars.bottom - ime).coerceAtLeast(0) else 0
        root.setPadding(
            bars.left,
            bars.top,
            bars.right,
            if (scrollingContent != null) ime else maxOf(bars.bottom, ime),
        )
        scrollingContent?.updatePadding(bottom = contentBottom + behind)
        fabs.forEachIndexed { i, fab ->
            fab.updateLayoutParams<ViewGroup.MarginLayoutParams> { bottomMargin = fabMargins[i] + behind }
        }
        insets
    }
    if (isAttachedToWindow) ViewCompat.requestApplyInsets(this)
    else doOnAttach { ViewCompat.requestApplyInsets(it) }
}

private fun View.findScrollingContent(): View? {
    val queue = ArrayDeque<View>().apply { add(this@findScrollingContent) }
    while (queue.isNotEmpty()) {
        val v = queue.removeFirst()
        if (v is RecyclerView || v is ScrollView || v is NestedScrollView) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) queue.add(v.getChildAt(i))
    }
    return null
}

private fun View.findFabs(out: MutableList<FloatingActionButton> = mutableListOf()): List<FloatingActionButton> {
    if (this is FloatingActionButton) out += this
    if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).findFabs(out)
    return out
}
