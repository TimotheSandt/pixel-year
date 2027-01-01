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

    private val gestureState = MutableStateFlow(readGestures())

    /**
     * Combien de fois le widget a changé la note de chaque jour, par la barre ou « Annuler ».
     * Une note en cours dans l'app, plus ancienne que ce geste, est dépassée.
     */
    val gestures: StateFlow<Map<LocalDate, Int>> = gestureState.asStateFlow()

    fun gestureOf(date: LocalDate): Int = gestures.value[date] ?: 0

    @Synchronized
    fun countGesture(date: LocalDate) {
        val counts = gestures.value + (date to gestureOf(date) + 1)
        preferences.edit { putStringSet(GESTURES, counts.map { (day, count) -> "$day|$count" }.toSet()) }
        gestureState.value = counts
    }

    /** La note du widget pour [date], si [global] est toujours celle qu'elle a écrite. */
    fun of(date: LocalDate, global: Int?): QuickNote? = notes.value.of(date, global)

    /**
     * Retient [note], qui vient d'être écrite. Après plusieurs cases touchées, « Annuler » revient toujours
     * à la dernière note entrée normalement : on garde celle d'avant la première. Retomber sur cette note,
     * c'est l'avoir de nouveau : il n'y a plus rien à annuler.
     */
    @Synchronized
    fun record(note: QuickNote) {
        val kept = of(note.date, note.previous)?.copy(written = note.written) ?: note
        store(if (kept.written == kept.previous) state.value - note.date else state.value + (note.date to kept))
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

    private fun readGestures(): Map<LocalDate, Int> = preferences.getStringSet(GESTURES, null).orEmpty().associate { line ->
        val (date, count) = line.split('|')
        LocalDate.parse(date) to count.toInt()
    }

    private companion object {
        const val GESTURES = "gestures"
        const val NOTES = "notes"
    }
}

fun Map<LocalDate, QuickNote>.of(date: LocalDate, global: Int?): QuickNote? = this[date]?.takeIf { it.written == global }
