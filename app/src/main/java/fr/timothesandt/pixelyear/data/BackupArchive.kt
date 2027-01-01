package fr.timothesandt.pixelyear.data

import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Un export avec photos ou vidéos : une archive ZIP qui contient le même JSON, et les copies dans « photos/ »
 * et « videos/ ». Les informations de chaque original sont dans « infos/ ». Sans elles, l'export reste le simple fichier JSON.
 * Tout passe par petits morceaux : une archive peut dépasser 4 Go sans remplir la mémoire.
 */
object BackupArchive {
    const val EXTENSION = ".jpg"

    /** « vid » : un autre format que le téléphone sait lire. */
    val VIDEO_EXTENSIONS = setOf("mp4", "webm", "mkv", "vid")
    private const val JSON = "pixel-year.json"
    private const val PHOTOS = "photos/"
    private const val VIDEOS = "videos/"
    private const val INFOS = "infos/"
    private const val INFO_EXTENSION = ".json"
    private const val MAX_JSON = 50L * 1024 * 1024
    private const val MAX_INFO = 200L * 1024
    private const val MAX_PHOTO = 30L * 1024 * 1024

    /** Le seul nom de photo accepté : ni dossier, ni « .. », ni lien. */
    private val NAME = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.([a-z0-9]{3,4})")

    fun isPhotoName(name: String): Boolean = extension(name) == "jpg"
    fun isVideoName(name: String): Boolean = extension(name) in VIDEO_EXTENSIONS

    private fun extension(name: String): String? = NAME.matchEntire(name)?.groupValues?.last()
    private fun pathOf(name: String) = (if (isVideoName(name)) VIDEOS else PHOTOS) + name

    /** Où [read] prépare les informations de la photo [name]. */
    fun infoFile(staging: File, name: String) = File(staging, name + INFO_EXTENSION)

    /**
     * [infoOf] donne les informations d'une photo, en JSON, si on les a.
     * [onBytes] reçoit ce qui vient d'être écrit ; il peut lever une exception pour tout arrêter.
     */
    suspend fun write(
        backup: Backup,
        output: OutputStream,
        fileOf: (String) -> File,
        infoOf: suspend (String) -> String? = { null },
        onBytes: (Int) -> Unit = {},
    ) {
        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(JSON))
            zip.write(BackupFile.write(backup).toByteArray())
            zip.closeEntry()
            backup.content.photoFiles.forEach { name ->
                // Déjà compressées : les recompresser ne ferait que perdre du temps.
                zip.setLevel(if (isVideoName(name)) Deflater.NO_COMPRESSION else Deflater.BEST_SPEED)
                zip.putNextEntry(ZipEntry(pathOf(name)))
                fileOf(name).inputStream().use { it.copyTo(zip, onBytes) }
                zip.closeEntry()
                infoOf(name)?.let {
                    zip.setLevel(Deflater.BEST_SPEED)
                    zip.putNextEntry(ZipEntry(INFOS + name + INFO_EXTENSION))
                    zip.write(it.toByteArray())
                    zip.closeEntry()
                }
            }
        }
    }

    /**
     * Lit un export, avec ou sans photos ni vidéos, et vérifie tout. Les fichiers sont préparés dans [staging] ;
     * rien d'autre n'est écrit. [isMedia] dit si un fichier préparé est bien une image ou une vidéo lisible,
     * [hasRoom] s'il reste assez de place pour la suite. [onBytes] : comme pour [write].
     */
    fun read(
        input: InputStream,
        staging: File,
        isMedia: (File) -> Boolean,
        hasRoom: () -> Boolean = { true },
        onBytes: (Int) -> Unit = {},
    ): Backup {
        val start = BufferedInputStream(input)
        start.mark(2)
        val zipped = start.read() == 'P'.code && start.read() == 'K'.code
        start.reset()
        if (!zipped) {
            val backup = BackupFile.read(start.limitedTo(MAX_JSON).readBytes().decodeToString())
            if (backup.content.photoFiles.isNotEmpty()) throw BackupException.Invalid("Photos annoncées mais absentes")
            return backup
        }
        val backup = try {
            unpack(ZipInputStream(start), staging, hasRoom, onBytes)
        } catch (e: IOException) {
            // Un téléphone plein ne rend pas le fichier mauvais.
            throw if (hasRoom()) BackupException.Invalid("Archive abîmée", e) else BackupException.NoSpace()
        }
        backup.content.photoFiles.forEach { name ->
            val file = File(staging, name)
            if (!file.isFile || !isMedia(file)) throw BackupException.Invalid("Photo ou vidéo absente ou illisible")
        }
        return backup
    }

    private fun unpack(zip: ZipInputStream, staging: File, hasRoom: () -> Boolean, onBytes: (Int) -> Unit): Backup {
        var json: String? = null
        generateSequence { zip.nextEntry }.forEach { entry ->
            val name = entry.name.substringAfter('/')
            when {
                entry.name == JSON -> json = zip.limitedTo(MAX_JSON).readBytes().decodeToString()
                (isPhotoName(name) || isVideoName(name)) && entry.name == pathOf(name) -> {
                    val source = if (isVideoName(name)) zip else zip.limitedTo(MAX_PHOTO)
                    var unchecked = ROOM_EVERY
                    File(staging, name).outputStream().use { file ->
                        source.copyTo(file) {
                            unchecked += it
                            // Une vidéo peut être énorme : la place se surveille pendant la copie.
                            if (unchecked >= ROOM_EVERY) {
                                unchecked = 0
                                if (!hasRoom()) throw BackupException.NoSpace()
                            }
                            onBytes(it)
                        }
                    }
                }
                isInfoPath(entry.name) -> infoFile(staging, name.removeSuffix(INFO_EXTENSION))
                    .writeBytes(zip.limitedTo(MAX_INFO).readBytes())
                // Le reste est ignoré, sans jamais servir de chemin.
            }
        }
        return BackupFile.read(json ?: throw BackupException.Invalid("Archive sans données"))
    }

    private fun isInfoPath(path: String): Boolean {
        val name = path.removePrefix(INFOS).removeSuffix(INFO_EXTENSION)
        return path == INFOS + name + INFO_EXTENSION && (isPhotoName(name) || isVideoName(name))
    }

    private fun InputStream.copyTo(output: OutputStream, onBytes: (Int) -> Unit) {
        val buffer = ByteArray(BUFFER)
        while (true) {
            val read = read(buffer)
            if (read < 0) return
            onBytes(read)
            output.write(buffer, 0, read)
        }
    }

    /** Refuse un contenu démesuré avant qu'il ne remplisse la mémoire ou le téléphone. */
    private fun InputStream.limitedTo(max: Long): InputStream = object : InputStream() {
        private var left = max

        override fun read(): Int = this@limitedTo.read().also { if (it >= 0) count(1) }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            this@limitedTo.read(buffer, offset, length).also { if (it > 0) count(it) }

        private fun count(read: Int) {
            left -= read
            if (left < 0) throw BackupException.Invalid("Fichier trop gros")
        }
    }

    private const val BUFFER = 64 * 1024
    private const val ROOM_EVERY = 16L * 1024 * 1024
}
