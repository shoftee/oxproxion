package io.github.stardomains3.oxproxion

import android.content.Context
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * The image options a model offers, asked one dialog after another: aspect ratio, resolution,
 * quality, output format. Options the model does not have are skipped. Each choice is saved
 * for that model as soon as its dialog is confirmed.
 */
class ImageGenOptionsDialogs(
    private val context: Context,
    private val prefs: SharedPreferencesHelper,
) {
    fun show(model: String, caps: ChatViewModel.ImageGenCapabilities) {
        if (caps.aspectRatios.isEmpty() && caps.resolutions.isEmpty() &&
            caps.qualities.isEmpty() && caps.outputFormats.isEmpty()
        ) {
            Toast.makeText(
                context,
                "This model has no configurable image options.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        showImageAspectRatioDialog(model, caps)
    }

    private fun showImageAspectRatioDialog(
        model: String,
        caps: ChatViewModel.ImageGenCapabilities
    ) {
        if (caps.aspectRatios.isEmpty()) {
            showImageResolutionDialog(model, caps)
            return
        }

        // "Default" first = omit the field from the request (provider default applies)
        val options = listOf("Default") + caps.aspectRatios
        val current = prefs.getOpenRouterImageAspectRatio(model)
        var selected = current

        MaterialAlertDialogBuilder(context)
            .setTitle("Aspect Ratio")
            .setSingleChoiceItems(
                options.toTypedArray(),
                options.indexOf(current).takeIf { it >= 0 } ?: 0
            ) { _, which ->
                selected = if (which == 0) null else options[which]
            }
            .setPositiveButton("Next") { _, _ ->
                prefs.saveOpenRouterImageAspectRatio(model, selected)
                showImageResolutionDialog(model, caps)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showImageResolutionDialog(model: String, caps: ChatViewModel.ImageGenCapabilities) {
        if (caps.resolutions.isEmpty()) {
            showImageQualityDialog(model, caps)
            return
        }

        val options = listOf("Default") + caps.resolutions
        val current = prefs.getOpenRouterImageResolution(model)
        var selected = current

        MaterialAlertDialogBuilder(context)
            .setTitle("Resolution")
            .setSingleChoiceItems(
                options.toTypedArray(),
                options.indexOf(current).takeIf { it >= 0 } ?: 0
            ) { _, which ->
                selected = if (which == 0) null else options[which]
            }
            .setPositiveButton("Next") { _, _ ->
                prefs.saveOpenRouterImageResolution(model, selected)
                showImageQualityDialog(model, caps)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showImageQualityDialog(model: String, caps: ChatViewModel.ImageGenCapabilities) {
        if (caps.qualities.isEmpty()) {
            showImageOutputFormatDialog(model, caps)
            return
        }

        val options = listOf("Default") + caps.qualities
        val current = prefs.getOpenRouterImageQuality(model)
        var selected = current

        MaterialAlertDialogBuilder(context)
            .setTitle("Quality")
            .setSingleChoiceItems(
                options.toTypedArray(),
                options.indexOf(current).takeIf { it >= 0 } ?: 0
            ) { _, which ->
                selected = if (which == 0) null else options[which]
            }
            .setPositiveButton("Next") { _, _ ->
                prefs.saveOpenRouterImageQuality(model, selected)
                showImageOutputFormatDialog(model, caps)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }


    private fun showImageOutputFormatDialog(
        model: String,
        caps: ChatViewModel.ImageGenCapabilities
    ) {
        if (caps.outputFormats.isEmpty()) return

        val options = listOf("Default") + caps.outputFormats
        val current = prefs.getOpenRouterImageOutputFormat(model)
        var selected = current

        MaterialAlertDialogBuilder(context)
            .setTitle("Output Format")
            .setSingleChoiceItems(
                options.toTypedArray(),
                options.indexOf(current).takeIf { it >= 0 } ?: 0
            ) { _, which ->
                selected = if (which == 0) null else options[which]
            }
            .setPositiveButton("Save") { _, _ ->
                prefs.saveOpenRouterImageOutputFormat(model, selected)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
