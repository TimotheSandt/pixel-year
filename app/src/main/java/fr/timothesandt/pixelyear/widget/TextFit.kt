package fr.timothesandt.pixelyear.widget

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.annotation.IdRes
import kotlin.math.min

/**
 * Mesure les textes des widgets avec la taille de police du téléphone. Un widget ne sait pas choisir
 * lui-même une forme plus courte quand la place manque : on décide avant de l'envoyer.
 */
class TextFit(private val context: Context) {
    /** Largeur de [text] en dp, avec un peu de marge : la police de l'écran d'accueil peut différer. */
    fun width(text: String, sp: Float, bold: Boolean = false): Float =
        paint(sp, bold).measureText(text) * MARGIN / context.resources.displayMetrics.density

    /** La première des [forms] qui tient dans [available] dp, sinon la dernière. */
    fun choose(available: Float, sp: Float, bold: Boolean, vararg forms: String): String =
        forms.firstOrNull { width(it, sp, bold) <= available } ?: forms.last()

    /** Taille pour que [text] tienne sur une ligne de [available] dp, [sp] au plus. */
    fun lineSize(text: String, available: Float, sp: Float, bold: Boolean = true): Float =
        sp * min(1f, available / width(text, sp, bold))

    /** Taille pour que le plus long mot de [text] ne soit pas coupé en deux, [sp] au plus. */
    fun wordSize(text: String, available: Float, sp: Float): Float =
        // Android ne coupe pas avant « : ».
        text.replace(" :", "\u00A0:").split(' ').minOf { lineSize(it, available, sp) }

    fun ellipsize(text: String, available: Float, sp: Float): String {
        val pixels = available * context.resources.displayMetrics.density / MARGIN
        return TextUtils.ellipsize(text, paint(sp, bold = false), pixels, TextUtils.TruncateAt.END).toString()
    }

    private fun paint(sp: Float, bold: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, sp, context.resources.displayMetrics,
        )
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private companion object {
        const val MARGIN = 1.06f
    }
}

/** Écrit sur une ligne la plus longue des [forms] qui tient, et la réduit si même la dernière dépasse. */
fun RemoteViews.setLine(
    @IdRes id: Int,
    fit: TextFit,
    available: Float,
    sp: Float,
    vararg forms: String,
    bold: Boolean = true,
) {
    val text = fit.choose(available, sp, bold, *forms)
    setTextViewText(id, text)
    setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, fit.lineSize(text, available, sp, bold))
}
