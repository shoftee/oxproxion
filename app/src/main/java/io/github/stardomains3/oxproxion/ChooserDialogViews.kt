package io.github.stardomains3.oxproxion

import android.view.LayoutInflater
import android.view.View
import android.widget.RadioGroup
import android.widget.TextView
import com.google.android.material.radiobutton.MaterialRadioButton

/**
 * Fills the share sheet's choices: an optional subtitle and one radio row per title,
 * with [checkedIndex] preselected. Returns the group; read the choice with [checkedIndex].
 */
internal fun bindChooserOptions(
    body: View,
    subtitle: String?,
    titles: List<String>,
    checkedIndex: Int
): RadioGroup {
    val subtitleView = body.findViewById<TextView>(R.id.chooserSubtitle)
    if (subtitle == null) subtitleView.visibility = View.GONE else subtitleView.text = subtitle

    val group = body.findViewById<RadioGroup>(R.id.chooserOptions)
    val inflater = LayoutInflater.from(body.context)
    titles.forEachIndexed { index, title ->
        val row = inflater.inflate(R.layout.item_choice_option, group, false) as MaterialRadioButton
        row.id = View.generateViewId()
        row.text = title
        row.tag = index
        group.addView(row)
        if (index == checkedIndex) group.check(row.id)
    }
    return group
}

/** Position of the checked row, or -1 when nothing is checked. */
internal fun RadioGroup.checkedIndex(): Int =
    findViewById<View>(checkedRadioButtonId)?.tag as? Int ?: -1
