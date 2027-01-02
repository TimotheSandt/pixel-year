package fr.timothesandt.pixelyear.online

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * La seule porte de l'app vers une IA en ligne (`NetworkRulesTest`). Elle ne sert qu'à [OnlineWriter], qui l'appelle quand la
 * personne touche « Envoyer », « Tester », ou ouvre le choix d'un modèle, et jamais autrement.
 */
class Gateway {
    class Reply(val status: Int, val body: String)

    /** Une demande en cours, pour pouvoir la couper sans toucher aux autres. */
    class Call {
        @Volatile
        internal var connection: HttpURLConnection? = null

        @Volatile
        internal var cancelled = false

        /** Avant l'envoi du texte, rien ne part. Après, le service peut l'avoir déjà reçu, et le compter. */
        fun cancel() {
            cancelled = true
            connection?.disconnect()
        }
    }

    /** Remplacé dans les tests par une adresse du PC. */
    internal var open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }

    @Throws(IOException::class)
    fun post(url: URL, headers: Map<String, String>, body: String, call: Call = Call()): Reply = exchange(url, headers, body.toByteArray(), call, ANSWER, LARGEST)

    /** La liste des modèles, et rien d'autre. Celle d'un service qui en relie des centaines est longue. */
    @Throws(IOException::class)
    fun get(url: URL, headers: Map<String, String>): Reply = exchange(url, headers, null, Call(), LIST, LARGEST_LIST)

    /** Une demande, une réponse. Ni nouvel essai, ni redirection : la clé n'irait pas à une autre adresse. */
    private fun exchange(url: URL, headers: Map<String, String>, body: ByteArray?, call: Call, patience: Int, largest: Int): Reply {
        require(url.protocol == "https") { "Adresse non chiffrée" }
        val connection = open(url)
        call.connection = connection
        try {
            if (call.cancelled) throw IOException("Annulé")
            connection.requestMethod = if (body == null) "GET" else "POST"
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = CONNECT
            connection.readTimeout = patience
            headers.forEach(connection::setRequestProperty)
            if (body != null) {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use {
                    if (call.cancelled) throw IOException("Annulé")
                    it.write(body)
                }
            }
            val status = connection.responseCode
            val stream = if (status < HttpURLConnection.HTTP_BAD_REQUEST) connection.inputStream else connection.errorStream
            return Reply(status, stream?.use { it.readAtMost(largest) }.orEmpty())
        } finally {
            call.connection = null
            connection.disconnect()
        }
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
        const val LIST = 30_000
        const val LARGEST = 2_000_000
        const val LARGEST_LIST = 10_000_000
    }
}
