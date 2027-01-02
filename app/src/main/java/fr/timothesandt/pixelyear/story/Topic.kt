package fr.timothesandt.pixelyear.story

import fr.timothesandt.pixelyear.data.DatedPhoto
import fr.timothesandt.pixelyear.data.ReportPart
import fr.timothesandt.pixelyear.domain.MonthAverage
import fr.timothesandt.pixelyear.domain.ScoredDay
import fr.timothesandt.pixelyear.domain.Season
import fr.timothesandt.pixelyear.domain.Slice
import java.time.LocalDate
import java.time.YearMonth

/** Un chiffre à lire en gros et ce qu'il compte. [part] : ce que la personne doit avoir coché pour qu'il parte à une IA. */
data class Fact(val value: String, val label: String, val part: ReportPart = ReportPart.FIGURES)

/**
 * Un constat calculé par l'app. Une IA ne peut interpréter que cela, et doit dire sur lesquels elle s'appuie.
 *
 * [number] : son numéro dans la demande. [key] : le même constat d'un calcul à l'autre, pour un récap déjà enregistré.
 * [dates] : les jours derrière lui. [about] : ce qu'ils ont en commun (« avec « Sport » »), ou nul. [mood] : la note dont il parle.
 */
data class Finding(
    val number: Int,
    val key: String,
    val text: String,
    val dates: List<LocalDate>,
    val about: String? = null,
    val mood: Int? = null,
    val fact: Fact? = null,
    val part: ReportPart = ReportPart.FIGURES,
    /** Un texte de la personne, et non un calcul. */
    val words: Words? = null,
)

/** [id] : voir `Writing`. [head] : sa date, son heure et sa note. [text] : ses mots, sur une seule ligne. */
data class Words(val id: String, val head: String, val tags: List<String>, val text: String)

/** Ce qu'une story dessine. Tout vient des données : une IA ne fait que choisir laquelle montrer. */
sealed interface Scene {
    /** L'année du récap, ou un seul [month]. */
    data class Pixels(val average: Int, val month: YearMonth? = null) : Scene

    /** Une bande par année, toutes années confondues. [average] : leur moyenne. */
    data class Years(val average: Int, val rows: List<OneYear>) : Scene

    /** [days] : la note de chaque jour, du 1er janvier au 31 décembre, nulle sans note. */
    data class OneYear(val year: Int, val days: List<Int?>)
    data class Months(val months: List<MonthAverage>, val seasons: List<Slice<Season>>) : Scene

    /** Un grand chiffre. [score] : faux, c'est un nombre. */
    data class Big(val value: String, val label: String, val score: Boolean = false) : Scene
    data class Run(val days: List<ScoredDay>, val more: Int) : Scene
    data class Versus(val first: Side, val second: Side) : Scene
    data class Side(val score: Int, val label: String)
    data class Tiles(val rows: List<Tile>) : Scene
    data class Tile(val score: Int?, val title: String, val detail: String)
    data class Bars(val rows: List<Bar>) : Scene

    /** [share] de 0 à 1. [score] : la note qui la colore, nulle si ce n'est pas une note. */
    data class Bar(val name: String, val value: String, val share: Float, val score: Int?)
    data class Photos(val photos: List<DatedPhoto>) : Scene

    /** Les mots de la personne, exacts. */
    data class Words(val text: String, val from: String, val score: Int?) : Scene
}

/** Une story classique possible : l'app a de quoi la montrer. [id] : ce qu'une IA écrit pour la choisir, et ce qu'un récap gardé cite. */
data class Topic(
    val id: String,
    val title: String,
    val scene: Scene,
    /** De 2 à 4, sauf quand le dessin les montre déjà. */
    val facts: List<Fact> = emptyList(),
    /** Les jours de la page « Voir le détail ». */
    val dates: List<LocalDate> = emptyList(),
    /** Une réserve à lire sous les chiffres. */
    val note: String? = null,
    val part: ReportPart = ReportPart.FIGURES,
    /** Ce qu'elle montre, pour une IA. */
    val summary: String = title,
    /** La date et la note d'une citation partent ; son texte aussi, mais par la liste des citations. */
    val quote: Int? = null,
)

/** Les jours d'un tag à côté des autres, quelle que soit la portée. */
val Topic.isOfTag: Boolean get() = id.startsWith("graphique:") && ":tag:" in id
