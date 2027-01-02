package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer

class AddressIndexTest {
    private val header = "id;numero;rep;nom_voie;code_postal;code_insee;nom_commune;lon;lat;alias"

    private fun build(vararg rows: String, first: String = header): Pair<AddressIndex.Built, ByteArray> {
        val (built, write) = AddressIndex.build((listOf(first) + rows).joinToString("\n").reader().buffered())
        return built to ByteArrayOutputStream().also { DataOutputStream(it).use(write) }.toByteArray()
    }

    private fun index(vararg rows: String) = AddressIndex(ByteBuffer.wrap(build(*rows).second))

    private val rows = arrayOf(
        "a;39;;Rue Maurice Ribaud;69680;69271;Chassieu;4.950421;45.742908;",
        "b;41;bis;Rue Maurice Ribaud;69680;69271;Chassieu;4.950621;45.742908;",
        "c;9999;;Le Crépit;69170;69001;Affoux;4.409205;45.844753;",
        "d;12;B;\"Allée de \"\"l'Orme\"\"; haut\";69170;69001;Affoux;4.438625;45.835245;",
        "e;7;;Sans position;69170;69001;Affoux;;;",
    )

    @Test
    fun `la plus proche, avec son bis, et seulement de pres`() {
        val index = index(*rows)
        assertEquals(4, index.size)
        fun at(latitude: Double, longitude: Double) = index.nearest(Place(latitude, longitude))
        assertEquals("39 Rue Maurice Ribaud, 69680 Chassieu", at(45.742908, 4.950421)?.text)
        assertEquals("41 bis Rue Maurice Ribaud, 69680 Chassieu", at(45.742910, 4.950600)?.text)
        assertEquals("un lieu sans vrai numéro", "Le Crépit, 69170 Affoux", at(45.844753, 4.409205)?.text)
        assertEquals("12 B Allée de \"l'Orme\"; haut, 69170 Affoux", at(45.835245, 4.438625)?.text)
        assertEquals(50.0, at(45.742908 + 50 / 111_200.0, 4.950421)!!.distance, 0.5)
        assertNull("à 100 m, ce serait celle d'un autre", at(45.742908 + 100 / 111_200.0, 4.950421))
        assertNull(at(-45.0, 170.0))
    }

    @Test
    fun `le departement vient des adresses, Corse et outre-mer compris`() {
        fun code(insee: String) = build("a;1;;Rue;00000;$insee;Ville;4.0;45.0;").first.department
        assertEquals(listOf("69", "2B", "974", "01"), listOf("69271", "2B033", "97411", "01004").map(::code))
        assertEquals(4, build(*rows).first.count)
    }

    @Test
    fun `un autre fichier est refuse`() {
        assertThrows(AddressIndex.NotAddresses::class.java) { build("1;2;3", first = "a;b;c") }
        assertThrows(AddressIndex.NotAddresses::class.java) { build() }
        assertThrows(AddressIndex.NotAddresses::class.java) { AddressIndex.build("".reader().buffered()) }
        val bytes = build(*rows).second
        listOf(ByteArray(0), ByteArray(40), bytes.copyOf(bytes.size - 1), bytes + 0).forEach {
            assertThrows("${it.size}", IOException::class.java) { AddressIndex(ByteBuffer.wrap(it)) }
        }
    }

    @Test
    fun `beaucoup d'adresses, toujours triees`() {
        val many = List(70_000) { "x;${it % 4_000 + 1};;Voie ${it % 900};69000;69001;Ville;${4 + it % 300 * 0.001};${45 + it / 300 * 0.001};" }
        val index = index(*many.shuffled(kotlin.random.Random(3)).toTypedArray())
        assertEquals(70_000, index.size)
        listOf(0, 299, 300, 35_123, 69_999).forEach {
            val found = index.nearest(Place(45 + it / 300 * 0.001, 4 + it % 300 * 0.001))
            assertEquals("${it % 4_000 + 1} Voie ${it % 900}, 69000 Ville", found?.text)
        }
    }
}
