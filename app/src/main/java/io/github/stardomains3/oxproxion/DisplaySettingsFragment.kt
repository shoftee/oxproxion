package io.github.stardomains3.oxproxion

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.orbitalsonic.soniccolorpicker.views.ColorPickerView
import com.orbitalsonic.soniccolorpicker.picker.ColorPickerPopup

class DisplaySettingsFragment : Fragment(R.layout.fragment_settings_display) {
    private lateinit var prefs: SharedPreferencesHelper
    private lateinit var amoledContainer: View
    private lateinit var amoledSwitch: MaterialSwitch
    private lateinit var aiColorButton: View
    private lateinit var userColorButton: View

    private lateinit var aiTextColorButton: View
    private lateinit var userTextColorButton: View
    private val DEFAULT_AI_DAY = 0xFFFFFFFF.toInt()
    private val DEFAULT_AI_NIGHT = 0xFF2C2C2C.toInt()
    private val DEFAULT_USER_DAY = 0xFFEAEAEA.toInt()
    private val DEFAULT_USER_NIGHT = 0xFF222f3d.toInt()
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.applyEdgeToEdgeInsets()
        view.setupSettingsRows()

        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        val autoReaderModeSwitch = view.findViewById<MaterialSwitch>(R.id.autoReaderModeSwitch)
        toolbar.setNavigationOnClickListener { parentFragmentManager.popBackStack() }
        aiColorButton = view.findViewById(R.id.aiColorButton)
        userColorButton = view.findViewById(R.id.userColorButton)

        val aiDefaultButton = view.findViewById<MaterialButton>(R.id.aiColorDefaultButton)
        val userDefaultButton = view.findViewById<MaterialButton>(R.id.userColorDefaultButton)
        aiTextColorButton = view.findViewById(R.id.aiTextColorButton)
        userTextColorButton = view.findViewById(R.id.userTextColorButton)

        val aiTextDefaultButton = view.findViewById<MaterialButton>(R.id.aiTextColorDefaultButton)
        val userTextDefaultButton = view.findViewById<MaterialButton>(R.id.userTextColorDefaultButton)

        prefs = SharedPreferencesHelper(requireContext())
        val themeToggleGroup =
            view.findViewById<MaterialButtonToggleGroup>(R.id.themeToggleGroup)
        val preferFullscreenChatSwitch =
            view.findViewById<MaterialSwitch>(R.id.preferFullscreenChatSwitch)
        val floatingTranscribeSwitch =
            view.findViewById<MaterialSwitch>(R.id.floatingTranscribeSwitch)
        val keepScreenOnSwitch =
            view.findViewById<MaterialSwitch>(R.id.keepScreenOnSwitch)


        val fontButton = view.findViewById<View>(R.id.fontButton)
        val fontValue = view.findViewById<TextView>(R.id.fontValue)
        val fontSizeButton = view.findViewById<View>(R.id.fontSizeButton)
        val preferFullscreenChatRow = view.findViewById<View>(R.id.preferFullscreenChatRow)
        // in onViewCreated:
        amoledContainer = view.findViewById(R.id.amoledContainer)
        amoledSwitch = view.findViewById<MaterialSwitch>(R.id.amoledSwitch).apply {
            isChecked = prefs.isAmoledModeEnabled()
            setOnCheckedChangeListener { _, isChecked ->
                if (isChecked == prefs.isAmoledModeEnabled()) return@setOnCheckedChangeListener
                prefs.setAmoledModeEnabled(isChecked)
                requireActivity().recreate()
            }
        }

//val readingFocusDimSwitch = view.findViewById<MaterialSwitch>(R.id.readingFocusDimSwitch)


        // ---- Load current state ----
        when (prefs.getThemeMode()) {
            SharedPreferencesHelper.THEME_LIGHT -> themeToggleGroup.check(R.id.btnThemeLight)
            SharedPreferencesHelper.THEME_DARK  -> themeToggleGroup.check(R.id.btnThemeDark)
            else                                -> themeToggleGroup.check(R.id.btnThemeSystem)
        }
        preferFullscreenChatSwitch.isChecked = prefs.getPreferFullscreenChat()
        floatingTranscribeSwitch.isChecked = prefs.getFloatingTranscribeEnabled()
        keepScreenOnSwitch.isChecked = prefs.getKeepScreenOnPreference()
        // ---- Load state (with existing loads) ----
        autoReaderModeSwitch.isChecked = prefs.getAutoReaderModeOnResponse()
// Old toggle is disabled while the new one owns reader mode
        preferFullscreenChatRow.setRowEnabled(!autoReaderModeSwitch.isChecked)

        aiColorButton.setOnClickListener {
            val ctx = requireContext()
            val initial = prefs.getAiBubbleColor(ctx) ?: defaultFor(ctx, isAi = true)
            showColorPickerDialog("AI Bubble Color", initial) { prefs.setAiBubbleColor(ctx, it) }
        }
        userColorButton.setOnClickListener {
            val ctx = requireContext()
            val initial = prefs.getUserBubbleColor(ctx) ?: defaultFor(ctx, isAi = false)
            showColorPickerDialog("User Bubble Color", initial) { prefs.setUserBubbleColor(ctx, it) }
        }
        aiDefaultButton.setOnClickListener {
            prefs.resetAiBubbleColor(requireContext())
            updateColorRows()
        }
        userDefaultButton.setOnClickListener {
            prefs.resetUserBubbleColor(requireContext())
            updateColorRows()
        }
        // ---- Auto Reader Mode on New Message ----
        autoReaderModeSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.saveAutoReaderModeOnResponse(isChecked)
            if (isChecked) {
                // New mode owns reader-mode-on-send behavior: turn off & disable the old one
                preferFullscreenChatSwitch.isChecked = false
            }
            preferFullscreenChatRow.setRowEnabled(!isChecked)
        }
        aiTextColorButton.setOnClickListener {
            val ctx = requireContext()
            val initial = prefs.getAiTextColor(ctx) ?: resolveTextColorPrimary(ctx)
            showColorPickerDialog("AI Text Color", initial) { prefs.setAiTextColor(ctx, it) }
        }
        userTextColorButton.setOnClickListener {
            val ctx = requireContext()
            val initial = prefs.getUserTextColor(ctx) ?: resolveTextColorPrimary(ctx)
            showColorPickerDialog("User Text Color", initial) { prefs.setUserTextColor(ctx, it) }
        }
        aiTextDefaultButton.setOnClickListener {
            prefs.resetAiTextColor(requireContext())
            updateColorRows()
        }
        userTextDefaultButton.setOnClickListener {
            prefs.resetUserTextColor(requireContext())
            updateColorRows()
        }

        // readingFocusDimSwitch.isChecked = prefs.getReadingFocusDimEnabled()

        fontValue.text = prettyFontName(prefs.getSelectedFont())

        // ---- Theme Mode ----
        themeToggleGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                val mode = when (checkedId) {
                    R.id.btnThemeLight -> SharedPreferencesHelper.THEME_LIGHT
                    R.id.btnThemeDark  -> SharedPreferencesHelper.THEME_DARK
                    else               -> SharedPreferencesHelper.THEME_SYSTEM
                }
                prefs.saveThemeMode(mode)
                AppTheme.apply(mode)
            }
        }

        // ---- Prefer Fullscreen Chat ----
        preferFullscreenChatSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.savePreferFullscreenChat(isChecked)
        }

        // ---- Floating Immersive View Toggle ----
        floatingTranscribeSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.saveFloatingTranscribeEnabled(isChecked)
        }

        // ---- Keep Screen On ----
        keepScreenOnSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.saveKeepScreenOnPreference(isChecked)
            val window = requireActivity().window
            if (isChecked) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        view.findViewById<View>(R.id.themeInfoIcon).setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("About theme changes")
                .setMessage(
                    "Switching theme or AMOLED restarts the screen. " +
                            "Best done when:\n\n" +
                            "• No message is incoming\n" +
                            "• TTS is not playing\n" +
                            "• No tool approval is pending"
                )
                .setPositiveButton("Got it", null)
                .show()
        }




        /* readingFocusDimSwitch.setOnCheckedChangeListener { _, isChecked ->
             prefs.saveReadingFocusDimEnabled(isChecked)
         }*/


        // ---- Font: pop back to chat, then show the font dialog there ----
        fontButton.setOnClickListener {
            requestChatUi("font_dialog")
        }

        // ---- Font Size: pop back to chat, then show the +/- controls there ----
        fontSizeButton.setOnClickListener {
            requestChatUi("font_size")
        }
        updateAmoledVisibility()
        updateColorRows()
    }
    override fun onResume() {
        super.onResume()
        view?.findViewById<TextView>(R.id.fontValue)?.text =
            prettyFontName(prefs.getSelectedFont())
    }

    // 🔥 Tell ChatFragment to show something, then unwind to it.
    // Result is delivered synchronously to ChatFragment's listener, so
    // dialog/controls appear as the pops land the user back on the chat.
    private fun requestChatUi(action: String) {
        parentFragmentManager.setFragmentResult(
            ChatFragment.UI_REQUEST_KEY,
            Bundle().apply { putString("action", action) }
        )
        // Settings can be opened from the chat or from the chat list; either way end up in the chat.
        parentFragmentManager.openChat()
    }
    /** Each colour row shows its value (hex and swatch) and offers Reset only when customised. */
    private fun updateColorRows() {
        val root = view ?: return
        val ctx = requireContext()
        fun bind(valueId: Int, swatchId: Int, resetId: Int, color: Int?) {
            root.findViewById<TextView>(valueId).text =
                if (color == null) "Default" else "#%06X".format(0xFFFFFF and color)
            root.findViewById<View>(swatchId).apply {
                visibility = if (color == null) View.GONE else View.VISIBLE
                if (color != null) background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    setStroke(resources.displayMetrics.density.toInt(), ContextCompat.getColor(ctx, R.color.icon_secondary))
                }
            }
            root.findViewById<View>(resetId).visibility = if (color == null) View.GONE else View.VISIBLE
        }
        bind(R.id.aiColorValue, R.id.aiColorSwatch, R.id.aiColorDefaultButton, prefs.getAiBubbleColor(ctx))
        bind(R.id.userColorValue, R.id.userColorSwatch, R.id.userColorDefaultButton, prefs.getUserBubbleColor(ctx))
        bind(R.id.aiTextColorValue, R.id.aiTextColorSwatch, R.id.aiTextColorDefaultButton, prefs.getAiTextColor(ctx))
        bind(R.id.userTextColorValue, R.id.userTextColorSwatch, R.id.userTextColorDefaultButton, prefs.getUserTextColor(ctx))
    }

    // Show only when the *effective* theme is dark
    private fun updateAmoledVisibility() {
        val themeMode = prefs.getThemeMode()
        val systemDark = (resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val effectiveDark = when (themeMode) {
            SharedPreferencesHelper.THEME_DARK -> true
            SharedPreferencesHelper.THEME_LIGHT -> false
            else -> systemDark
        }
        amoledContainer.visibility = if (effectiveDark) View.VISIBLE else View.GONE
    }

    // "geologica_light" → "Geologica light" (good enough for a label)
    private fun prettyFontName(stored: String?): String {
        val name = stored?.takeIf { it.isNotBlank() } ?: "geologica_light"
        return name.replace("_", " ").replaceFirstChar { it.uppercase() }
    }
    private fun showColorPickerDialog(title: String, initialColor: Int, onSave: (Int) -> Unit) {
        val ctx = requireContext()
        val dialogView = layoutInflater.inflate(R.layout.dialog_color_picker, null)
        val picker = dialogView.findViewById<ColorPickerView>(R.id.colorPicker)
        val preview = dialogView.findViewById<View>(R.id.previewBubble)
        val hexLabel = dialogView.findViewById<TextView>(R.id.previewHexLabel)

        var picked = initialColor   // committed only on "Set Color"

        val updatePreview = { color: Int ->
            preview.background = previewDrawable(ctx, color)
            hexLabel.text = "#%06X".format(0xFFFFFF and color)
        }
        updatePreview(initialColor)

        picker.setInitialColor(initialColor)
        picker.subscribe(object : ColorPickerPopup.ColorPickerObserver() {
            override fun onColor(color: Int, fromUser: Boolean, shouldPropagate: Boolean) {
                picked = color
                updatePreview(color)
            }
            override fun onColorPicked(color: Int) { picked = color }
            override fun onCancel() { /* Cancel button handles dismissal */ }
        })

        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(dialogView)
            .create()

        dialogView.findViewById<MaterialButton>(R.id.cancelColorButton).setOnClickListener {
            dialog.dismiss()
        }
        dialogView.findViewById<MaterialButton>(R.id.setColorButton).setOnClickListener {
            onSave(picked)
            updateColorRows()
            dialog.dismiss()
        }

        dialog.show()
    }


    private fun previewDrawable(context: Context, color: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = 16f * context.resources.displayMetrics.density
        }
    private fun defaultFor(ctx: Context, isAi: Boolean): Int {
        val night = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        return when {
            isAi && night -> DEFAULT_AI_NIGHT
            isAi -> DEFAULT_AI_DAY
            night -> DEFAULT_USER_NIGHT
            else -> DEFAULT_USER_DAY
        }
    }

    private fun resolveTextColorPrimary(context: Context): Int {
        val tv = android.util.TypedValue()
        context.theme.resolveAttribute(android.R.attr.textColorPrimary, tv, true)
        return when {
            // Attr resolved to a plain color — use it directly
            tv.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT &&
                    tv.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT -> tv.data

            // Attr resolved to a ColorStateList resource — get its default color
            tv.resourceId != 0 -> ContextCompat.getColor(context, tv.resourceId)

            // Shouldn't happen, but don't crash on it
            else -> Color.BLACK
        }
    }


    private fun isSystemDark() =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES



}
