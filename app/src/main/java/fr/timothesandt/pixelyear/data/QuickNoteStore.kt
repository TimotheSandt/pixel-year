package fr.timothesandt.pixelyear.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/**
 * Les journées dont la note globale vient de la barre du widget, avec la dernière note entrée normalement.
 * Hors de la base et de l'export : une fois exportée, c'est une note comme une autre.
 */
class QuickNoteStore(context: Context) {
    private val preferences = context.getSharedPreferences("quick_notes", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())

    val notes: StateFlow<Map<LocalDate, QuickNote>> = state.asStateFlow()

    /** La note du widget pour [date], si [global] est toujours celle qu'elle a écrite. */
    fun of(date: LocalDate, global: Int?): QuickNote? = notes.value.of(date, global)

    /**
     * Retient [note], qui vient d'être écrite. Après plusieurs cases touchées, « Annuler » revient toujours
     * à la dernière note entrée normalement : on garde celle d'avant la première.
     */
    @Synchronized
    fun record(note: QuickNote) {
        val first = of(note.date, note.previous)
        store(state.value + (note.date to (first?.copy(written = note.written) ?: note)))
    }

    /** La note de [date] devient une note normale. */
    @Synchronized
    fun validate(date: LocalDate) {
        if (date in state.value) store(state.value - date)
    }

    @Synchronized
    fun clear() = store(emptyMap())

    private fun store(notes: Map<LocalDate, QuickNote>) {
        preferences.edit {
            putStringSet(NOTES, notes.values.map { "${it.date}|${it.written}|${it.previous ?: ""}|${it.existed}" }.toSet())
        }
        state.value = notes
    }

    private fun read(): Map<LocalDate, QuickNote> = preferences.getStringSet(NOTES, null).orEmpty().map { line ->
        val (date, written, previous, existed) = line.split('|')
        QuickNote(LocalDate.parse(date), written.toInt(), previous.toIntOrNull(), existed.toBoolean())
    }.associateBy { it.date }

    private companion object {
        const val NOTES = "notes"
    }
}

fun Map<LocalDate, QuickNote>.of(date: LocalDate, global: Int?): QuickNote? = this[date]?.takeIf { it.written == global }
