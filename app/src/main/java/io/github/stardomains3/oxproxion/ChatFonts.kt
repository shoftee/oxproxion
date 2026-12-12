package io.github.stardomains3.oxproxion

import android.content.Context
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.annotation.FontRes
import androidx.annotation.StyleRes
import androidx.core.content.res.ResourcesCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.stardomains3.oxproxion.databinding.ItemFontOptionBinding

/**
 * A font the chat can be shown in. [key] is what the preference stores and is the name of the
 * font resource; a null [fontRes] is the system font.
 */
data class ChatFont(
    val key: String,
    val displayName: String,
    @FontRes val fontRes: Int?,
    @StyleRes val styleRes: Int,
)

object ChatFonts {
    @FontRes
    private val FALLBACK = R.font.geologica_light

    /** Every font on offer, in the order the picker lists them. */
    val all: List<ChatFont> = listOf(
        ChatFont("system_default", "System Default", null, R.style.Theme_Oxproxion),
        ChatFont("alansans_regular", "Alan Sans Regular", R.font.alansans_regular, R.style.Font_AlanSansRegular),
        ChatFont(
            "atkinsonhyperlegiblemono_regular",
            "Atkinson Mono",
            R.font.atkinsonhyperlegiblemono_regular,
            R.style.Font_AtkinsonhyperlegiblemonoRegular
        ),
        ChatFont(
            "atkinsonhyperlegiblenext_regular",
            "Atkinson Next",
            R.font.atkinsonhyperlegiblenext_regular,
            R.style.Font_AtkinsonhyperlegiblenextRegular
        ),
        ChatFont(
            "alexandria_regular", "Alexandria Regular", R.font.alexandria_regular, R.style.Font_AlexandriaRegular
        ),
        ChatFont("aronesans_regular", "Arone Sans Regular", R.font.aronesans_regular, R.style.Font_AroneSansRegular),
        ChatFont(
            "funneldisplay_regular",
            "Funnel Display Regular",
            R.font.funneldisplay_regular,
            R.style.Font_FunnelDisplayRegular
        ),
        ChatFont("geologica_light", "Geologica Light", R.font.geologica_light, R.style.Font_GeologicaLight),
        ChatFont(
            "googlesansflex_regular",
            "Google Sans Flex Regular",
            R.font.googlesansflex_regular,
            R.style.Font_GoogleSansFlexRegular
        ),
        ChatFont(
            "instrumentsans_regular",
            "Instrument Sans Regular",
            R.font.instrumentsans_regular,
            R.style.Font_InstrumentSansRegular
        ),
        ChatFont("lexend_regular", "Lexend Regular", R.font.lexend_regular, R.style.Font_LexendRegular),
        ChatFont(
            "merriweather_24pt_regular",
            "Merriweather 24pt Regular",
            R.font.merriweather_24pt_regular,
            R.style.Font_Merriweather24ptRegular
        ),
        ChatFont(
            "merriweathersans_light",
            "Merriweather Sans Light",
            R.font.merriweathersans_light,
            R.style.Font_MerriweathersansLight
        ),
        ChatFont("mplus2_regular", "M Plus 2 Regular", R.font.mplus2_regular, R.style.Font_MPlus2Regular),
        ChatFont("nokora_regular", "Nokora Regular", R.font.nokora_regular, R.style.Font_NokoraRegular),
        ChatFont("notosans_regular", "Noto Sans Regular", R.font.notosans_regular, R.style.Font_NotoSansRegular),
        ChatFont("notoserif_regular", "Noto Serif", R.font.notoserif_regular, R.style.Font_NotoSerifRegular),
        ChatFont("opensans_regular", "Open Sans Regular", R.font.opensans_regular, R.style.Font_OpenSansRegular),
        ChatFont("outfit_regular", "Outfit Regular", R.font.outfit_regular, R.style.Font_OutfitRegular),
        ChatFont("poppins_regular", "Poppins Regular", R.font.poppins_regular, R.style.Font_PoppinsRegular),
        ChatFont("readexpro_regular", "Readex Pro Regular", R.font.readexpro_regular, R.style.Font_ReadexProRegular),
        ChatFont("roboto_regular", "Roboto Regular", R.font.roboto_regular, R.style.Font_RobotoRegular),
        ChatFont(
            "robotoserif_regular", "Roboto Serif Regular", R.font.robotoserif_regular, R.style.Font_RobotoSerifRegular
        ),
        ChatFont(
            "sourceserif4_regular",
            "Source Serif 4 Regular",
            R.font.sourceserif4_regular,
            R.style.Font_SourceSerif4Regular
        ),
        ChatFont(
            "tasaorbiter_regular", "Tasa Orbiter Regular", R.font.tasaorbiter_regular, R.style.Font_TasaOrbiterRegular
        ),
        ChatFont(
            "ubuntusans_regular", "Ubuntu Sans Regular", R.font.ubuntusans_regular, R.style.Font_UbuntuSansRegular
        ),
        ChatFont("vendsans_regular", "Vend Sans Regular", R.font.vendsans_regular, R.style.Font_VendSansRegular),
    )

    /**
     * The typeface for the saved font [key]. A key that names no font here (one from a version
     * that offered it, say) gets the fallback font.
     */
    fun typefaceForKey(context: Context, key: String?): Typeface? {
        val font = all.firstOrNull { it.key == key }
        return if (font == null) loadOrDefault(context, FALLBACK) else typeface(context, font)
    }

    /** The typeface of [font]; the fallback font if its file cannot be loaded. */
    fun typeface(context: Context, font: ChatFont): Typeface? {
        val fontRes = font.fontRes ?: return Typeface.DEFAULT
        return try {
            ResourcesCompat.getFont(context, fontRes)
        } catch (e: Exception) {
            loadOrDefault(context, FALLBACK)
        }
    }

    private fun loadOrDefault(context: Context, @FontRes fontRes: Int): Typeface? = try {
        ResourcesCompat.getFont(context, fontRes)
    } catch (e: Exception) {
        Typeface.DEFAULT
    }
}

/**
 * Lets the user pick the chat font from a list in which every name is drawn in its own font.
 * The choice is saved, then handed to [onPicked] to be applied.
 */
fun showFontPickerDialog(
    context: Context,
    prefs: SharedPreferencesHelper,
    onPicked: (Typeface?) -> Unit,
) {
    val fonts = ChatFonts.all
    val currentKey = prefs.getSelectedFont()
    val selectedIndex = fonts.indexOfFirst { it.key == currentKey }

    // Created before the list so that a row can dismiss it.
    val dialog = MaterialAlertDialogBuilder(context)
        .setTitle("Select Font")
        .setNegativeButton("Cancel", null)
        .create()

    val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val row = ItemFontOptionBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return object : RecyclerView.ViewHolder(row.root) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val font = fonts[position]
            val radio = ItemFontOptionBinding.bind(holder.itemView).root
            radio.text = font.displayName
            radio.typeface = ChatFonts.typeface(radio.context, font)
            radio.isChecked = position == selectedIndex
            radio.setOnClickListener {
                prefs.saveSelectedFont(font.key)
                onPicked(ChatFonts.typeface(context, font))
                dialog.dismiss()
            }
        }

        override fun getItemCount() = fonts.size
    }

    dialog.setView(RecyclerView(context).apply {
        layoutManager = LinearLayoutManager(context)
        this.adapter = adapter
        if (selectedIndex >= 0) scrollToPosition(selectedIndex)
    })
    dialog.show()
}
