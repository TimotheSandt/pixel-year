package fr.timothesandt.pixelyear.download

import android.content.Context
import fr.timothesandt.pixelyear.domain.DepartmentFile
import fr.timothesandt.pixelyear.domain.DetailedMap

/** Ce qu'on peut télécharger, écrit dans l'app : la liste s'ouvre sans rien demander à personne. Lire hors du fil de l'interface. */
class DownloadLists(private val context: Context) {
    val maps: List<DetailedMap> by lazy { lines("cartes.tsv").mapNotNull(DetailedMap::of).sortedBy { it.name } }
    val addresses: List<DepartmentFile> by lazy { lines("adresses.tsv").mapNotNull(DepartmentFile::of) }

    private fun lines(file: String) = context.assets.open("downloads/$file").bufferedReader().use { it.readLines() }
}

/** La taille date du jour où la liste a été écrite : ces fichiers changent chaque jour. */
fun DetailedMap.asDownload() = Downloadable(id, name, address, bytes, isExact = false)

/** [working] : le fichier compressé et ce que l'app en garde existent un moment ensemble. */
fun DepartmentFile.asDownload() = Downloadable(id, name, address, bytes, isExact = false, working = bytes)
