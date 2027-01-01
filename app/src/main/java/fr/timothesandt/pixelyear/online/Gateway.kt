package fr.timothesandt.pixelyear.online

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * La seule porte de l'app vers Internet : aucun autre fichier n'ouvre de connexion (`NetworkRulesTest`). Elle ne sert qu'à
 * [OnlineWriter], qui l'appelle quand la personne touche « Envoyer », et jamais autrement.
 */
class Gateway {
    class Reply(val status: Int, val body: String)

    /** Remplacé dans les tests par une adresse du PC. */
    internal var open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }

    @Volatile
    private var current: HttpURLConnection? = null

    /** Une demande, une réponse. Ni nouvel essai, ni redirection : la clé n'irait pas à une autre adresse. */
    @Throws(IOException::class)
    fun post(url: URL, headers: Map<String, String>, body: String): Reply {
        require(url.protocol == "https") { "Adresse non chiffrée" }
        val connection = open(url)
        current = connection
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = CONNECT
            connection.readTimeout = ANSWER
            connection.doOutput = true
            headers.forEach(connection::setRequestProperty)
            val bytes = body.toByteArray()
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            val stream = if (status < HttpURLConnection.HTTP_BAD_REQUEST) connection.inputStream else connection.errorStream
            return Reply(status, stream?.use { it.readAtMost(LARGEST) }.orEmpty())
        } finally {
            current = null
            connection.disconnect()
        }
    }

    /** Coupe la demande en cours. Le service peut l'avoir déjà reçue, et la compter. */
    fun cancel() {
        current?.disconnect()
    }

    private fun java.io.InputStream.readAtMost(limit: Int): String {
        val read = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = read(buffer)
            if (count < 0) return read.toString("UTF-8")
            read.write(buffer, 0, count)
            if (read.size() > limit) throw IOException("Réponse démesurée")
        }
    }

    private companion object {
        const val CONNECT = 20_000

        /** Une grande IA réfléchit avant de répondre, sans rien envoyer pendant ce temps. */
        const val ANSWER = 240_000
        const val LARGEST = 2_000_000
    }
}
