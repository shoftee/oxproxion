package io.github.stardomains3.oxproxion

import android.text.InputType
import android.view.View
import android.view.ViewGroup
import androidx.core.view.children
import androidx.core.view.doOnPreDraw
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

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

/** A one-field text dialog for a settings row; [onOk] gets the trimmed text. */
fun Fragment.showTextEntryDialog(
    title: String,
    hint: String,
    current: String,
    inputType: Int = InputType.TYPE_CLASS_TEXT,
    onOk: (String) -> Unit,
) {
    val content = layoutInflater.inflate(R.layout.dialog_rename_chat, null)
    ((content as ViewGroup).getChildAt(0) as TextInputLayout).hint = hint
    val edit = content.findViewById<TextInputEditText>(R.id.renameEdit)
    edit.inputType = inputType
    edit.setText(current)
    edit.setSelection(current.length)
    MaterialAlertDialogBuilder(requireContext())
        .setTitle(title)
        .setView(content)
        .setPositiveButton("OK") { _, _ -> onOk(edit.text?.toString()?.trim().orEmpty()) }
        .setNegativeButton("Cancel", null)
        .show()
    edit.requestFocus()
}

private fun View.forEachDescendant(action: (View) -> Unit) {
    action(this)
    if (this is ViewGroup) children.forEach { it.forEachDescendant(action) }
}
