package io.github.stardomains3.oxproxion

import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.Fragment
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Makes the toolbar's back arrow and system Back leave this screen, asking first when
 * [hasChanges] reports edits that were not saved. Call from onViewCreated.
 */
fun Fragment.guardUnsavedChanges(toolbar: MaterialToolbar, message: String, hasChanges: () -> Boolean) {
    fun leave() {
        if (!hasChanges()) {
            parentFragmentManager.popBackStack()
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Discard changes?")
            .setMessage(message)
            .setPositiveButton("Discard") { _, _ -> parentFragmentManager.popBackStack() }
            .setNegativeButton("Keep Editing", null)
            .show()
    }
    toolbar.setNavigationOnClickListener { leave() }
    requireActivity().onBackPressedDispatcher.addCallback(
        viewLifecycleOwner,
        object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        },
    )
}
