package io.github.stardomains3.oxproxion

import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.core.os.bundleOf
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/**
 * Editor for the WireGuard tunnel name. Auto-activation is the switch on the WireGuard row
 * in Network & API. Opened from that switch ([newInstance] with enableOnSave), saving
 * sends [RESULT_ENABLE] back so the row can ask for the tunnel permission and turn it on.
 */
class WireGuardSettingsFragment : Fragment(R.layout.fragment_settings_wireguard) {

    private lateinit var prefs: SharedPreferencesHelper
    private lateinit var saved: String
    private lateinit var nameLayout: TextInputLayout
    private lateinit var nameEdit: TextInputEditText

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()
        prefs = SharedPreferencesHelper(requireContext())
        saved = prefs.getWgTunnelName()

        nameLayout = view.findViewById(R.id.wgTunnelNameLayout)
        nameEdit = view.findViewById(R.id.wgTunnelNameEdit)
        if (savedInstanceState == null) nameEdit.setText(saved)
        nameEdit.doAfterTextChanged { nameLayout.error = null }

        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.menu.findItem(R.id.action_remove_wg).isVisible = saved.isNotBlank()
        toolbar.routeTextAction(R.id.action_save_wg)
        toolbar.setOnMenuItemClickListener {
            when (it.itemId) {
                R.id.action_save_wg -> save()
                R.id.action_remove_wg -> confirmRemove()
                else -> return@setOnMenuItemClickListener false
            }
            true
        }
        toolbar.setNavigationOnClickListener { leave() }
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = leave()
            },
        )
    }

    private fun draft() = nameEdit.text?.toString()?.trim().orEmpty()

    private fun save() {
        val name = draft()
        if (name.isBlank()) {
            nameLayout.error = "Tunnel name is required"
            return
        }
        prefs.saveWgTunnelName(name)
        if (arguments?.getBoolean(ARG_ENABLE_ON_SAVE) == true) {
            parentFragmentManager.setFragmentResult(RESULT_ENABLE, Bundle.EMPTY)
        }
        parentFragmentManager.popBackStack()
    }

    private fun confirmRemove() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Remove WireGuard")
            .setMessage("Turn auto-activate off and remove the tunnel name?")
            .setPositiveButton("Remove") { _, _ ->
                prefs.saveWgAutoEnabled(false)
                prefs.saveWgTunnelName("")
                parentFragmentManager.popBackStack()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun leave() {
        if (draft() == saved) {
            parentFragmentManager.popBackStack()
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Discard changes?")
            .setMessage("Your WireGuard changes have not been saved.")
            .setPositiveButton("Discard") { _, _ -> parentFragmentManager.popBackStack() }
            .setNegativeButton("Keep Editing", null)
            .show()
    }

    companion object {
        const val RESULT_ENABLE = "wireguard_enable"
        private const val ARG_ENABLE_ON_SAVE = "enable_on_save"

        fun newInstance(enableOnSave: Boolean = false) = WireGuardSettingsFragment().apply {
            arguments = bundleOf(ARG_ENABLE_ON_SAVE to enableOnSave)
        }
    }
}
