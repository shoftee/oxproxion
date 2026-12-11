package io.github.stardomains3.oxproxion

import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * WireGuard auto-activation for the LAN server. Changes are saved at once. Turning it on
 * needs a tunnel name and the WireGuard app's tunnel control permission.
 */
class WireGuardSettingsFragment : Fragment(R.layout.fragment_settings_wireguard) {

    private lateinit var prefs: SharedPreferencesHelper
    private lateinit var autoSwitch: MaterialSwitch
    private lateinit var tunnelValue: TextView
    private var binding = false

    // Registered at property initialization so view recreation never throws.
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            prefs.saveWgAutoEnabled(true)
        } else {
            Toast.makeText(
                requireContext(),
                "WireGuard tunnel control permission denied, so auto-activation stays off.",
                Toast.LENGTH_LONG
            ).show()
        }
        bind()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()
        view.setupSettingsRows()
        view.findViewById<MaterialToolbar>(R.id.toolbar)
            .setNavigationOnClickListener { parentFragmentManager.popBackStack() }

        prefs = SharedPreferencesHelper(requireContext())
        autoSwitch = view.findViewById(R.id.wgAutoSwitch)
        tunnelValue = view.findViewById(R.id.wgTunnelNameValue)

        autoSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (binding) return@setOnCheckedChangeListener
            if (!isChecked) {
                prefs.saveWgAutoEnabled(false)
            } else if (prefs.getWgTunnelName().isBlank()) {
                bind()
                editTunnelName { if (it.isNotBlank()) enable() }
            } else {
                enable()
            }
        }
        view.findViewById<View>(R.id.wgTunnelNameRow).setOnClickListener {
            editTunnelName { if (it.isBlank()) prefs.saveWgAutoEnabled(false) }
        }

        bind()
    }

    private fun editTunnelName(then: (String) -> Unit) {
        showTextEntryDialog("Tunnel Name", "Tunnel name (exact)", prefs.getWgTunnelName()) {
            prefs.saveWgTunnelName(it)
            then(it)
            bind()
        }
    }

    private fun enable() {
        if (ContextCompat.checkSelfPermission(requireContext(), CONTROL_TUNNELS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            prefs.saveWgAutoEnabled(true)
            bind()
        } else {
            bind()
            permissionLauncher.launch(CONTROL_TUNNELS)
        }
    }

    private fun bind() {
        binding = true
        autoSwitch.isChecked = prefs.getWgAutoEnabled()
        binding = false
        tunnelValue.text = prefs.getWgTunnelName().ifBlank { "Not set" }
    }

    private companion object {
        const val CONTROL_TUNNELS = "com.wireguard.android.permission.CONTROL_TUNNELS"
    }
}
