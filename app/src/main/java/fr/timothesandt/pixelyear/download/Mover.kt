package fr.timothesandt.pixelyear.download

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.FileChannel

/**
 * Déplace un gros fichier d'un stockage à l'autre, où un simple renommage est refusé, sans jamais en avoir deux exemplaires :
 * le dernier morceau est copié, puis retiré de la source, et ainsi de suite. Coupé au milieu, [move] reprend où il en était avec
 * la même [target], qui doit donc être effacée avant un autre fichier : la taille de la source dit ce qui reste.
 */
object Mover {
    /** [piece] : ce qui existe deux fois pendant un instant. */
    @Throws(IOException::class)
    fun move(source: File, target: File, piece: Long, onProgress: (Long) -> Unit = {}) {
        val started = target.length() > 0
        // Tout était passé : seule la fin du rangement manquait.
        if (started && !source.exists()) return
        if (!started && source.length() == 0L) throw IOException("Fichier disparu")
        if (!started && source.renameTo(target)) return
        val total = if (started) target.length() else source.length()
        RandomAccessFile(source, "rw").use { from ->
            RandomAccessFile(target, "rw").use { to ->
                // Sa taille entière d'abord : elle dira, après une coupure, qu'un déplacement est commencé.
                if (!started) to.setLength(total)
                var left = from.length()
                while (left > 0) {
                    val start = maxOf(0, left - piece)
                    copy(from.channel, to.channel, start, left - start)
                    // Écrit pour de bon avant d'être retiré de l'autre côté.
                    to.channel.force(false)
                    from.setLength(start)
                    left = start
                    onProgress(total - left)
                }
            }
        }
        source.delete()
    }

    private fun copy(from: FileChannel, to: FileChannel, start: Long, count: Long) {
        var done = 0L
        while (done < count) {
            val moved = from.transferTo(start + done, count - done, to.position(start + done))
            if (moved <= 0) throw IOException("Lecture interrompue")
            done += moved
        }
    }
}
