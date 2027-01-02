package fr.timothesandt.pixelyear

import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.online.MapService
import fr.timothesandt.pixelyear.ai.LocalAi
import fr.timothesandt.pixelyear.domain.DownloadRules
import fr.timothesandt.pixelyear.download.DownloadLists
import fr.timothesandt.pixelyear.report.PhoneWriter
import fr.timothesandt.pixelyear.ui.map.NO_NETWORK
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException

/** Internet ne sert qu'au récap écrit en ligne, demandé ou autorisé à l'avance, à la carte en ligne et aux fichiers demandés par « Télécharger ». Android ne sait pas le limiter : ces tests gardent les trois portes. */
@RunWith(AndroidJUnit4::class)
class NetworkRulesTest {
    private val sources = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.toList()
    private fun using(pattern: String) = sources.filter { Regex(pattern).containsMatchIn(it.readText()) }.map { it.name }.toSet()

    @Test
    fun `une porte pour le rapport, une pour les fichiers, et un appelant chacune`() {
        assertTrue("les fichiers sont bien lus", sources.size > 100)
        val network = "openConnection|openStream\\(|HttpsURLConnection|java\\.net\\.(\\*|Socket\\b|ServerSocket|Datagram|MulticastSocket|http)|java\\.nio\\.channels\\.(\\*|Socket|Datagram|Asynchronous)|" +
            "javax\\.net\\.(\\*|SocketFactory|ssl\\.SSLSocket)|SSLSocketFactory|DownloadManager|WebView\\b|CronetEngine|HttpEngine|ConnectivityManager|android\\.net\\.(http|wifi|Network)\\b"
        assertEquals(setOf("Gateway.kt", "Fetcher.kt"), using(network))
        assertEquals(setOf("Fetcher.kt", "Downloads.kt"), using("\\bPhoneFetcher\\b|fetcher\\.start"))
        assertEquals("un téléchargement ne part que d'un bouton", setOf("DownloadPart.kt"), using("downloads\\.start\\("))
        assertEquals(setOf("Gateway.kt", "OnlineWriter.kt"), using("\\bGateway\\b|gateway\\."))
        assertEquals("OkHttp ne sert qu'à refuser le réseau à la carte, ou à la porte de la carte en ligne", setOf("MapLibreSurface.kt", "MapGate.kt"), using("okhttp3"))
        assertEquals("aucune adresse d'Internet à ouvrir ailleurs", setOf("Gateway.kt", "OnlineFormat.kt"), using("java\\.net\\.(URL|URLConnection|\\*)\\b|java\\.net\\.\\*|toURL\\(|\\bURL\\("))
        assertEquals(
            "qui touche au service, l'app ne faisant que le créer",
            setOf("PixelYearApplication.kt", "Reports.kt", "Recaps.kt", "ReportScreen.kt", "StoryScreen.kt", "AisScreen.kt", "ConnectionScreen.kt", "ModelScreen.kt"), using("onlineWriter"),
        )
        fun calls(pattern: String) = sources.associate { it.name to Regex(pattern).findAll(it.readText()).count() }.filterValues { it > 0 }
        assertEquals("« Envoyer » et l'IA autorisée passent par le même endroit", mapOf("Reports.kt" to 1), calls("onlineWriter\\.ai\\("))
        assertEquals("seuls l'ouverture d'un récap et la fin d'un mois ou d'une année demandent sans geste ; refaire, mettre à jour et réessayer sont des boutons", mapOf("StoryScreen.kt" to 2, "ReportScreen.kt" to 2, "Recaps.kt" to 1), calls("reports\\.ask\\("))
        assertEquals("l'accord ne se donne que sur la page qui dit ce qui partira", mapOf("ConsentScreen.kt" to 1), calls("reports\\.consent\\("))
        assertTrue("et la porte le revérifie", "if (app.reports.writer.value != ReportWriter.NOBODY) order.text" in sources.single { it.name == "OnlineWriter.kt" }.readText())
        assertEquals("aucun écran n'envoie lui-même", setOf("Reports.kt"), using("\\bai\\.write\\("))
        assertEquals("envoyer ne s'appelle pas autrement", mapOf("OnlineWriter.kt" to 2), calls("(?<!\\.)\\bsend\\("))
        assertEquals("« Tester » est un bouton", mapOf("AisScreen.kt" to 1), calls("writer\\.test\\("))
        assertEquals("ouvrir le choix d'un modèle, ou « Relire la liste »", mapOf("ModelScreen.kt" to 2), calls("onlineWriter\\.readModels\\("))
    }

    @Test
    fun `une seule porte pour la carte en ligne, trois services et rien d'autre`() {
        assertEquals(setOf("tiles.openfreemap.org", "tiles.maps.eox.at", "photon.komoot.io"), MapService.entries.map { it.host }.toSet())
        assertEquals("qui crée la porte, et qui la donne à MapLibre", setOf("MapGate.kt", "OnlineMap.kt", "OnlineTiles.kt"), using("\\bMapGate\\(|\\bgate\\."))
        assertEquals("un seul client ouvert, et un fermé", mapOf("MapGate.kt" to 1, "MapLibreSurface.kt" to 1), count("OkHttpClient\\.Builder\\("))
        assertEquals("une recherche part d'un seul endroit : le bouton", mapOf("OnlineParts.kt" to 1), count("online\\.search\\("))
        assertEquals("la carte ne se connecte que là, selon l'accord", setOf("OnlineTiles.kt"), using("setConnected\\((?!false)"))
        assertEquals(setOf("MapLibreSurface.kt", "OnlineTiles.kt"), using("setOkHttpClient"))
        assertEquals("aucune zone téléchargée en avance", emptySet<String>(), using("createOfflineRegion|OfflineRegion\\b"))
        assertEquals(
            "l'accord ne se donne que depuis l'interrupteur, après l'explication",
            mapOf("OnlineParts.kt" to 1), count("online\\.accept\\("),
        )
        assertFalse("rien au démarrage : l'app ne fait que la créer", "onlineMap." in sources.single { it.name == "PixelYearApplication.kt" }.readText())
    }

    private fun count(pattern: String) = sources.associate { it.name to Regex(pattern).findAll(it.readText()).count() }.filterValues { it > 0 }

    @Test
    fun `les fichiers ne viennent que de trois sites, et de rien d'autre`() {
        assertEquals(setOf("huggingface.co", "download.geofabrik.de", "adresse.data.gouv.fr"), DownloadRules.SITES)
        val lists = DownloadLists(ApplicationProvider.getApplicationContext())
        val all = listOf(LocalAi.MODEL.download, PhoneWriter.MODEL.download) + lists.maps.map { it.address } + lists.addresses.map { it.address }
        assertEquals(emptyList<String>(), all.filterNot(DownloadRules::isAllowed))
        listOf(
            "http://huggingface.co/a", "https://huggingface.co", "https://huggingface.co/", "https://huggingface.co.exemple.fr/a", "https://moi@huggingface.co/a",
            "https://huggingface.co:8443/a", "https://huggingface.co/a?jour=12", "https://huggingface.co/../a", "https://huggingface.co/a#b", "file:///data/a", "",
        ).forEach { assertFalse(it, DownloadRules.isAllowed(it)) }
    }

    @Test
    fun `la carte refuse toute adresse avant de se connecter`() {
        val refused = assertThrows(IOException::class.java) { NO_NETWORK.newCall(Request.Builder().url("http://127.0.0.1:9/").build()).execute() }
        assertEquals("La carte n'utilise pas Internet", refused.message)
        val surface = sources.single { it.name == "MapLibreSurface.kt" }.readText()
        assertTrue("MapLibre.setConnected(false)" in surface && "HttpRequestUtil.setOkHttpClient(NO_NETWORK)" in surface)
    }

    @Test
    fun `rien ne part en clair, et seuls les certificats d'Android comptent`() {
        val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
        assertEquals(0, app.applicationInfo.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC)
        val parser = app.resources.getXml(R.xml.network_security_config)
        val tags = generateSequence { parser.next().takeIf { it != XmlPullParser.END_DOCUMENT } }.filter { it == XmlPullParser.START_TAG }
            .map { parser.name to (0 until parser.attributeCount).map(parser::getAttributeValue) }.toList()
        assertEquals(
            listOf("network-security-config" to emptyList(), "base-config" to listOf("false"), "trust-anchors" to emptyList(), "certificates" to listOf("system")),
            tags,
        )
    }
}
