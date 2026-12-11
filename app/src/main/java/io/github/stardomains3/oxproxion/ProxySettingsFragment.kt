package io.github.stardomains3.oxproxion

import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.core.os.bundleOf
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/**
 * Editor for the proxy's type, host and port. Whether the proxy is in use is the switch on
 * the Proxy row in Network & API; opened from that switch ([newInstance] with
 * enableOnSave), saving also turns the proxy on.
 */
class ProxySettingsFragment : Fragment(R.layout.fragment_settings_proxy) {
    private val viewModel: ChatViewModel by activityViewModels()

    private lateinit var prefs: SharedPreferencesHelper
    private lateinit var saved: AppProxyConfig
    private lateinit var typeToggle: MaterialButtonToggleGroup
    private lateinit var hostLayout: TextInputLayout
    private lateinit var hostEdit: TextInputEditText
    private lateinit var portLayout: TextInputLayout
    private lateinit var portEdit: TextInputEditText

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()
        prefs = SharedPreferencesHelper(requireContext())
        saved = prefs.getProxyConfig()

        typeToggle = view.findViewById(R.id.proxyTypeToggle)
        hostLayout = view.findViewById(R.id.proxyHostLayout)
        hostEdit = view.findViewById(R.id.proxyHostEdit)
        portLayout = view.findViewById(R.id.proxyPortLayout)
        portEdit = view.findViewById(R.id.proxyPortEdit)

        if (savedInstanceState == null) {
            typeToggle.check(
                if (saved.mode == AppProxyMode.SOCKS5) R.id.proxyTypeSocks else R.id.proxyTypeHttp
            )
            hostEdit.setText(saved.host)
            if (saved.port > 0) portEdit.setText(saved.port.toString())
        }
        hostEdit.doAfterTextChanged { hostLayout.error = null }
        portEdit.doAfterTextChanged { portLayout.error = null }

        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.menu.findItem(R.id.action_remove_proxy).isVisible = saved != AppProxyConfig()
        toolbar.routeTextAction(R.id.action_save_proxy)
        toolbar.setOnMenuItemClickListener {
            when (it.itemId) {
                R.id.action_save_proxy -> save()
                R.id.action_remove_proxy -> confirmRemove()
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

    private fun draft() = saved.copy(
        mode = if (typeToggle.checkedButtonId == R.id.proxyTypeSocks) AppProxyMode.SOCKS5 else AppProxyMode.HTTP,
        host = hostEdit.text?.toString()?.trim().orEmpty(),
        port = portEdit.text?.toString()?.trim()?.toIntOrNull() ?: 0,
    )

    private fun save() {
        val draft = draft()
        // validationError() reports the host first; check each field against a valid other one.
        val hostError = draft.copy(port = 1).validationError()
        val portError = draft.copy(host = "proxy").validationError()
        hostLayout.error = hostError
        portLayout.error = portError
        if (hostError != null || portError != null) return

        val enable = arguments?.getBoolean(ARG_ENABLE_ON_SAVE) == true
        commit(draft.copy(enabled = draft.enabled || enable))
    }

    private fun confirmRemove() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Remove Proxy")
            .setMessage("Turn the proxy off and remove its settings?")
            .setPositiveButton("Remove") { _, _ -> commit(AppProxyConfig()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun commit(config: AppProxyConfig) {
        prefs.saveProxyConfig(config)
        viewModel.refreshPublicHttpClient()
        parentFragmentManager.popBackStack()
    }

    private fun leave() {
        if (draft() == saved) {
            parentFragmentManager.popBackStack()
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Discard changes?")
            .setMessage("Your proxy changes have not been saved.")
            .setPositiveButton("Discard") { _, _ -> parentFragmentManager.popBackStack() }
            .setNegativeButton("Keep Editing", null)
            .show()
    }

    companion object {
        private const val ARG_ENABLE_ON_SAVE = "enable_on_save"

        fun newInstance(enableOnSave: Boolean = false) = ProxySettingsFragment().apply {
            arguments = bundleOf(ARG_ENABLE_ON_SAVE to enableOnSave)
        }
    }
}
