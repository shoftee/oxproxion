package io.github.stardomains3.oxproxion

import android.view.View
import android.view.ViewGroup
import androidx.core.view.children
import androidx.core.view.doOnPreDraw
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * Wires the Material 3 list rows of a settings screen (see res/values/settings_styles.xml).
 *
 * Rows tagged "switch_row" toggle their switch when tapped anywhere. Switches are also
 * snapped to their initial state before the first frame, so they do not animate into
 * place when the screen opens.
 */
fun View.setupSettingsRows() {
    forEachDescendant { row ->
        if (row is ViewGroup && row.tag == "switch_row") {
            val switch = row.children.filterIsInstance<MaterialSwitch>().firstOrNull()
                ?: return@forEachDescendant
            row.setOnClickListener { if (switch.isEnabled) switch.toggle() }
        }
    }
    doOnPreDraw { it.jumpDrawablesToCurrentState() }
}

/** Enables or disables a row together with its title, summary and trailing control. */
fun View.setRowEnabled(enabled: Boolean) {
    isEnabled = enabled
    if (this is ViewGroup) children.forEach { it.setRowEnabled(enabled) }
}

private fun View.forEachDescendant(action: (View) -> Unit) {
    action(this)
    if (this is ViewGroup) children.forEach { it.forEachDescendant(action) }
}
