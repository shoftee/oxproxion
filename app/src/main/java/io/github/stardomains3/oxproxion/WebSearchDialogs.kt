package io.github.stardomains3.oxproxion

import android.content.Context
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** The web search setup: engine, then context size, then maximum results. */
object WebSearchDialogs {
    fun show(context: Context, prefs: SharedPreferencesHelper) {
        val engines = listOf(
            "default" to "Default (Native if available, fallback Exa)",
            "native" to "Native (Provider's built-in search)",
            "exa" to "Exa (Always use Exa search)",
            "firecrawl" to "Firecrawl (Always use Firecrawl search. Uses your BYOK credits)",
            "parallel" to "Parallel (Always use Parallel search)"
        )

        val currentEngine = prefs.getWebSearchEngine()
        var selectedEngine = currentEngine

        MaterialAlertDialogBuilder(context)
            .setTitle("Web Search Engine")
            .setSingleChoiceItems(
                engines.map { it.second }.toTypedArray(),
                engines.indexOfFirst { it.first == currentEngine }.takeIf { it >= 0 } ?: 0
            ) { _, which ->
                selectedEngine = engines[which].first
            }
            .setPositiveButton("Save") { _, _ ->
                prefs.saveWebSearchEngine(selectedEngine)
                showContextSize(context, prefs)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showContextSize(context: Context, prefs: SharedPreferencesHelper) {
        val sizes = listOf(
            "low" to "Low (Minimal context, basic queries)",
            "medium" to "Medium (Moderate context, general queries)",
            "high" to "High (Extensive context, detailed research)"
        )

        val currentSize = prefs.getWebSearchContextSize()
        var selectedSize = currentSize

        MaterialAlertDialogBuilder(context)
            .setTitle("Search Context Size")
            .setSingleChoiceItems(
                sizes.map { it.second }.toTypedArray(),
                sizes.indexOfFirst { it.first == currentSize }.takeIf { it >= 0 } ?: 1 // Default to medium
            ) { _, which ->
                selectedSize = sizes[which].first
            }
            .setPositiveButton("Save") { _, _ ->
                prefs.saveWebSearchContextSize(selectedSize)
                showMaxResults(context, prefs)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
    private fun showMaxResults(context: Context, prefs: SharedPreferencesHelper) {
        // Generate list 1 to 20
        val options = (1..20).toList()
        val optionsStrings = options.map { it.toString() }.toTypedArray()

        val currentMax = prefs.getWebSearchMaxResults()
        var selectedMax = currentMax

        MaterialAlertDialogBuilder(context)
            .setTitle(dialogTitleWithNote("Max Search Results", "Higher values increase costs"))
            .setSingleChoiceItems(
                optionsStrings,
                options.indexOf(currentMax).takeIf { it >= 0 } ?: 4 // Index 4 is '5'
            ) { _, which ->
                selectedMax = options[which]
            }
            .setPositiveButton("Save") { _, _ ->
                // Final save step
                prefs.saveWebSearchMaxResults(selectedMax)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
