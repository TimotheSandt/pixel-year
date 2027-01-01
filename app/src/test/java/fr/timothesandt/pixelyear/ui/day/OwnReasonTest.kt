package fr.timothesandt.pixelyear.ui.day

import org.junit.Assert.assertEquals
import org.junit.Test

class OwnReasonTest {
    /** Le texte vu dans le moment, puis celui de la journée si l'on revient sans y toucher. */
    private fun roundTrip(day: String?, written: String?): Pair<String?, String?> {
        val own = OwnReason.of(day, written)
        return own.text to own.backTo(day, own.text)
    }

    @Test
    fun `seul l'ajout passe dans le moment, et le retour rend le texte exact`() {
        assertEquals("puis foot" to "Calme puis foot", roundTrip("Calme", "Calme puis foot"))
        assertEquals(", puis foot" to "Calme, puis foot", roundTrip("Calme", "Calme, puis foot"))
        assertEquals("Foot" to "Calme\n\nFoot", roundTrip("Calme", "Calme\n\nFoot"))
        assertEquals("Foot" to "Foot", roundTrip(null, "Foot"))
        assertEquals(null to null, roundTrip("Calme", null))
        assertEquals("rien d'ajouté", null to null, roundTrip("Calme", "Calme"))
    }

    @Test
    fun `un texte reecrit suit en entier, meme efface`() {
        assertEquals("Foot" to "Foot", roundTrip("Calme", "Foot"))
        assertEquals("" to "", roundTrip("Calme", ""))
    }

    @Test
    fun `ecrit dans le moment puis ramene, il s'ajoute au texte de la journee`() {
        val own = OwnReason.of("Calme", null)
        assertEquals("Calme\nFoot", own.backTo("Calme", "Foot"))
        assertEquals("Foot", own.backTo(null, "Foot"))
        assertEquals(null, own.backTo("Calme", "  "))
    }
}
