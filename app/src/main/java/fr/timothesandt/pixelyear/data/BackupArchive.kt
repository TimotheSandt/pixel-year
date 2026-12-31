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
 * Un export avec photos : une archive ZIP qui contient le même JSON et les copies dans « photos/ ».
 * Sans photos, l'export reste le simple fichier JSON.
 */
object BackupArchive {
    const val EXTENSION = ".jpg"
    private const val JSON = "pixel-year.json"
    private const val FOLDER = "photos/"
    private const val MAX_JSON = 50L * 1024 * 1024
    private const val MAX_PHOTO = 30L * 1024 * 1024

    /** Le seul nom de photo accepté : ni dossier, ni « .. », ni lien. */
    private val NAME = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.jpg")

    fun isPhotoName(name: String): Boolean = NAME.matches(name)

    fun write(backup: Backup, output: OutputStream, fileOf: (String) -> File) {
        ZipOutputStream(output.buffered()).use { zip ->
            // Les photos sont déjà compressées.
            zip.setLevel(Deflater.BEST_SPEED)
            zip.putNextEntry(ZipEntry(JSON))
            zip.write(BackupFile.write(backup).toByteArray())
            zip.closeEntry()
            backup.content.photos.forEach { photo ->
                zip.putNextEntry(ZipEntry("$FOLDER${photo.file}"))
                fileOf(photo.file).inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /**
     * Lit un export, avec ou sans photos, et vérifie tout. Les photos sont préparées dans [staging] ;
     * rien d'autre n'est écrit. [isImage] dit si un fichier préparé est bien une image, [hasRoom] s'il reste
     * assez de place pour la suivante.
     */
    fun read(input: InputStream, staging: File, isImage: (File) -> Boolean, hasRoom: () -> Boolean = { true }): Backup {
        val start = BufferedInputStream(input)
        start.mark(2)
        val zipped = start.read() == 'P'.code && start.read() == 'K'.code
        start.reset()
        if (!zipped) {
            val backup = BackupFile.read(start.limitedTo(MAX_JSON).readBytes().decodeToString())
            if (backup.content.photos.isNotEmpty()) throw BackupException.Invalid("Photos annoncées mais absentes")
            return backup
        }
        val backup = try {
            unpack(ZipInputStream(start), staging, hasRoom)
        } catch (e: IOException) {
            throw BackupException.Invalid("Archive abîmée", e)
        }
        backup.content.photos.forEach { photo ->
            val file = File(staging, photo.file)
            if (!file.isFile || !isImage(file)) throw BackupException.Invalid("Photo absente ou illisible")
        }
        return backup
    }

    private fun unpack(zip: ZipInputStream, staging: File, hasRoom: () -> Boolean): Backup {
        var json: String? = null
        generateSequence { zip.nextEntry }.forEach { entry ->
            val name = entry.name.removePrefix(FOLDER)
            when {
                entry.name == JSON -> json = zip.limitedTo(MAX_JSON).readBytes().decodeToString()
                entry.name.startsWith(FOLDER) && isPhotoName(name) -> {
                    if (!hasRoom()) throw BackupException.NoSpace()
                    File(staging, name).outputStream().use { zip.limitedTo(MAX_PHOTO).copyTo(it) }
                }
                // Le reste est ignoré, sans jamais servir de chemin.
            }
        }
        return BackupFile.read(json ?: throw BackupException.Invalid("Archive sans données"))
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
}
