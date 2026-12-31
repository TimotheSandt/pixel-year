package fr.timothesandt.pixelyear.widget

import android.content.Context
import androidx.core.content.edit
import fr.timothesandt.pixelyear.data.QuickNote
import java.time.LocalDate

/** Garde la dernière note rapide, pour pouvoir l'annuler même si Android a fermé l'app entre-temps. */
class QuickNoteStore(context: Context) {
    private val preferences = context.getSharedPreferences("quick_note", Context.MODE_PRIVATE)

    fun read(): QuickNote? {
        val date = preferences.getString(DATE, null)?.let(LocalDate::parse) ?: return null
        return QuickNote(
            date = date,
            written = preferences.getInt(WRITTEN, 0),
            previous = preferences.getInt(PREVIOUS, NONE).takeIf { it != NONE },
            existed = preferences.getBoolean(EXISTED, true),
        )
    }

    fun save(note: QuickNote) = preferences.edit(commit = true) {
        putString(DATE, note.date.toString())
        putInt(WRITTEN, note.written)
        putInt(PREVIOUS, note.previous ?: NONE)
        putBoolean(EXISTED, note.existed)
    }

    fun clear() = preferences.edit { clear() }

    private companion object {
        const val DATE = "date"
        const val WRITTEN = "written"
        const val PREVIOUS = "previous"
        const val EXISTED = "existed"
        const val NONE = -1
    }
}
