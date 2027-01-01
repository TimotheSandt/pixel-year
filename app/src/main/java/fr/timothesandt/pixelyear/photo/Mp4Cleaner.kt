package fr.timothesandt.pixelyear.photo

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Retire d'une vidéo MP4, MOV ou 3GP tout ce qui peut dire où elle a été prise, sans la réencoder.
 * Un tel fichier est une suite de boîtes (taille, nom, contenu). Les boîtes d'informations deviennent des
 * boîtes vides de même taille : rien ne bouge, l'image, le son, le sens et le HDR restent identiques.
 * Les pistes qui ne sont ni image ni son, comme un trajet GPS, sont vidées avec leurs données.
 */
object Mp4Cleaner {
    /** Ce qu'il faut effacer. [names] : où renommer une boîte en « free ». [tail] : la fin du fichier, à remettre en forme. */
    class Plan internal constructor(internal val names: List<Long>, internal val wipes: List<LongRange>, internal val tail: LongRange?)

    private class Box(val type: String, val start: Long, val content: Long, val end: Long)

    /** La structure n'est pas comprise : on ne peut rien garantir. */
    private class Unknown : IOException("Structure inconnue")

    /** Ce qu'il faut effacer de [file], ou nul si ce n'est pas un fichier qu'on sait nettoyer à coup sûr. */
    fun plan(file: FileChannel): Plan? = try {
        Planner(file).plan()
    } catch (_: Unknown) {
        null
    }

    /** Applique [plan] au même contenu. */
    fun clean(file: FileChannel, plan: Plan) {
        plan.wipes.forEach { range ->
            var at = range.first
            while (at <= range.last) {
                val size = minOf(ZEROS.toLong(), range.last + 1 - at).toInt()
                at += file.writeAll(ByteBuffer.allocate(size), at)
            }
        }
        plan.names.forEach { file.writeAll(ByteBuffer.wrap(FREE), it) }
        plan.tail?.let {
            val size = (it.last + 1 - it.first).toInt()
            file.writeAll(ByteBuffer.allocate(8).putInt(size).put(FREE).apply { flip() }, it.first)
        }
    }

    private fun FileChannel.writeAll(bytes: ByteBuffer, at: Long): Int {
        var written = 0
        while (bytes.hasRemaining()) written += write(bytes, at + written)
        return written
    }

    private class Planner(private val file: FileChannel) {
        private val names = mutableListOf<Long>()
        private val wipes = mutableListOf<LongRange>()
        private var fragmented = false
        private var droppedTrack = false

        fun plan(): Plan {
            val top = boxes(0, file.size(), lenient = true)
            if (top.firstOrNull()?.type !in FIRST || top.none { it.type == "moov" } || top.none { it.type == "mdat" }) throw Unknown()
            top.forEach {
                when (it.type) {
                    "moov" -> movie(it)
                    "moof" -> fragment(it)
                    !in TOP -> drop(it)
                }
            }
            // Dans un fichier en morceaux, les données d'une piste ne se retrouvent pas de façon sûre.
            if (fragmented && droppedTrack) throw Unknown()
            // Ce qui traîne après la dernière boîte : certains appareils y ajoutent leurs informations.
            val tail = top.last().end until file.size()
            wipe(tail.first, file.size())
            return Plan(names, wipes, tail.takeIf { file.size() - it.first in 8..Int.MAX_VALUE })
        }

        private fun movie(moov: Box) = children(moov).forEach {
            when (it.type) {
                "trak" -> track(it)
                // En-têtes compressés.
                "cmov" -> throw Unknown()
                !in MOVIE -> drop(it)
            }
        }

        private fun track(trak: Box) {
            val parts = children(trak)
            val media = children(parts.only("mdia"))
            val handler = media.only("hdlr")
            val kind = read(handler.content + 8, 4).string()
            if (kind == "vide" || kind == "soun") {
                parts.forEach { if (it.type !in TRACK) drop(it) }
                media.forEach { if (it.type in INFORMATION) drop(it) }
                val minf = media.only("minf")
                (children(minf) + children(children(minf).only("stbl"))).forEach { if (it.type in INFORMATION) drop(it) }
            } else {
                droppedTrack = true
                samples(children(children(media.only("minf")).only("stbl")))
                drop(trak)
            }
        }

        private fun fragment(moof: Box) {
            fragmented = true
            children(moof).forEach { part ->
                if (part.type in INFORMATION) drop(part)
                if (part.type == "traf") children(part).forEach { if (it.type in INFORMATION) drop(it) }
            }
        }

        /** Efface les données d'une piste, rangées par paquets au milieu de celles de l'image et du son. */
        private fun samples(table: List<Box>) {
            val offsets = table.find { it.type == "stco" || it.type == "co64" } ?: throw Unknown()
            val wide = offsets.type == "co64"
            val chunks = table(offsets, skip = 4, if (wide) 8 else 4) { if (wide) it.long else it.int.toUnsigned() }
            if (chunks.isEmpty()) return
            val groups = table(table.only("stsc"), skip = 4, 12) { Triple(it.int, it.int, it.int).let { (first, count) -> first - 1 to count } }
            val sizes = table.only("stsz")
            val same = read(sizes.content + 4, 4).int.toUnsigned()
            val each = if (same == 0L) table(sizes, skip = 8, 4) { it.int.toUnsigned() } else emptyList()
            var sample = 0
            chunks.forEachIndexed { chunk, offset ->
                val count = groups.lastOrNull { it.first <= chunk }?.second ?: throw Unknown()
                if (count < 0 || (same == 0L && sample + count > each.size)) throw Unknown()
                val size = if (same == 0L) (sample until sample + count).sumOf { each[it] } else same * count
                if (offset < 0 || offset + size > file.size()) throw Unknown()
                wipe(offset, offset + size)
                sample += count
            }
        }

        /** Les lignes d'un tableau : [skip] octets, le nombre de lignes, puis des lignes de [width] octets. */
        private fun <T> table(box: Box, skip: Int, width: Int, row: (ByteBuffer) -> T): List<T> {
            val count = read(box.content + skip, 4).int
            val from = box.content + skip + 4
            if (count < 0 || count.toLong() * width > minOf(box.end - from, MAX_TABLE)) throw Unknown()
            val bytes = read(from, count * width)
            return List(count) { row(bytes.apply { position(it * width) }) }
        }

        private fun children(box: Box) = boxes(box.content, box.end, lenient = false)

        private fun List<Box>.only(type: String): Box = find { it.type == type } ?: throw Unknown()

        /** [lenient] : au premier niveau, des octets sans forme après les données ne rendent pas le fichier illisible. */
        private fun boxes(from: Long, to: Long, lenient: Boolean): List<Box> = buildList {
            var at = from
            while (at < to) {
                // Un MOV termine parfois ses listes par quatre octets nuls.
                if (to - at < 8) {
                    if (lenient || to - at == 4L) break else throw Unknown()
                }
                val head = read(at, 8)
                val short = head.int.toUnsigned()
                val type = head.string()
                val extended = short == 1L
                if (extended && to - at < 16) throw Unknown()
                val size = when {
                    extended -> read(at + 8, 8).long
                    short == 0L -> to - at
                    else -> short
                }
                val content = at + if (extended) 16 else 8
                if (size < content - at || size > to - at) {
                    if (lenient && any { it.type == "moov" } && any { it.type == "mdat" }) break else throw Unknown()
                }
                add(Box(type, at, content, at + size))
                at += size
            }
        }

        private fun read(at: Long, size: Int): ByteBuffer {
            val bytes = ByteBuffer.allocate(size)
            while (bytes.hasRemaining()) if (file.read(bytes, at + bytes.position()) < 0) throw Unknown()
            return bytes.apply { flip() }
        }

        private fun drop(box: Box) {
            names += box.start + 4
            wipe(box.content, box.end)
        }

        private fun wipe(from: Long, to: Long) {
            if (to > from) wipes += from until to
        }

        private fun ByteBuffer.string() = ByteArray(4).also { get(it) }.toString(Charsets.ISO_8859_1)
        private fun Int.toUnsigned() = toLong() and 0xFFFFFFFFL
    }

    private val FIRST = setOf("ftyp", "moov", "mdat", "wide", "free", "skip", "styp")
    private val TOP = setOf("ftyp", "mdat", "wide", "styp", "sidx", "mfra", "pdin")
    private val MOVIE = setOf("mvhd", "mvex", "iods")
    private val TRACK = setOf("tkhd", "edts", "tref", "mdia", "tapt", "clip", "matt")
    private val INFORMATION = setOf("udta", "meta", "uuid", "free", "skip")
    private val FREE = "free".toByteArray()
    private const val ZEROS = 64 * 1024
    private const val MAX_TABLE = 64L * 1024 * 1024
}
