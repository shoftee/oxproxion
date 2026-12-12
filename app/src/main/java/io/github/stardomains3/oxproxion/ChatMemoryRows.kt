package io.github.stardomains3.oxproxion

import android.graphics.Rect
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.doOnNextLayout
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider

/**
 * Drives res/layout/settings_chat_memory_rows.xml. A count of Int.MAX_VALUE means "all messages";
 * any other count is shown on the slider. [onChange] gets the new count when the user changes it.
 */
class ChatMemoryRows(root: View, private val onChange: (Int) -> Unit) {

    private val limitSwitch = root.findViewById<MaterialSwitch>(R.id.chatMemoryLimitSwitch)
    private val sliderRow = root.findViewById<View>(R.id.chatMemorySliderRow)
    private val slider = root.findViewById<Slider>(R.id.chatMemorySlider)
    private val countValue = root.findViewById<TextView>(R.id.chatMemoryCountValue)
    private var binding = false

    init {
        slider.setLabelFormatter { it.toInt().toString() }
        limitSwitch.setOnCheckedChangeListener { _, on ->
            if (binding) return@setOnCheckedChangeListener
            sliderRow.visibility = if (on) View.VISIBLE else View.GONE
            // The rows sit at the bottom of the screen; scroll the new slider into view, clear
            // of the navigation bar (the scroll container's bottom padding). requestRectangleOnScreen
            // cannot do this: ScrollView never scrolls past its child's bottom edge for it.
            if (on) sliderRow.doOnNextLayout { scrollIntoView(sliderRow) }
            onChange(if (on) slider.value.toInt() else Int.MAX_VALUE)
        }
        slider.addOnChangeListener { _, value, fromUser ->
            countValue.text = label(value.toInt())
            if (fromUser && !binding) onChange(value.toInt())
        }
    }

    fun bind(count: Int) {
        binding = true
        val limited = count != Int.MAX_VALUE
        limitSwitch.isChecked = limited
        if (limited) slider.value = snap(count)
        countValue.text = label(slider.value.toInt())
        sliderRow.visibility = if (limited) View.VISIBLE else View.GONE
        binding = false
    }

    private fun scrollIntoView(view: View) {
        val scroll = generateSequence(view.parent) { it.parent }
            .filterIsInstance<ScrollView>().firstOrNull() ?: return
        val rect = Rect(0, 0, view.width, view.height)
        scroll.offsetDescendantRectToMyCoords(view, rect)
        val target = rect.bottom + scroll.paddingBottom - scroll.height
        if (target > scroll.scrollY) scroll.smoothScrollTo(0, target)
    }

    /** The slider only takes values on its steps (2, 4 ... 20). */
    private fun snap(count: Int): Float {
        val from = slider.valueFrom.toInt()
        val step = slider.stepSize.toInt()
        val clamped = count.coerceIn(from, slider.valueTo.toInt())
        return (from + (clamped - from + step / 2) / step * step).toFloat()
    }

    private fun label(count: Int) = "Last $count messages"
}
