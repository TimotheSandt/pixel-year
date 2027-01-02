package fr.timothesandt.pixelyear.online

import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** Un faux service, sur ce PC seulement : il retient chaque demande et répond [status] et [body], ou ce que dit [answer]. */
class FakeService(private val status: Int = 200, private val body: String = "", private val headers: String = "", private val answer: (() -> String)? = null, private val beforeAnswer: () -> Unit = {}) : AutoCloseable {
    class Request(val line: String, val headers: Map<String, String>, val body: String)

    val requests = CopyOnWriteArrayList<Request>()
    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())

    init {
        thread(isDaemon = true) {
            try {
                while (true) server.accept().use(::serve)
            } catch (_: SocketException) {
                // Fermé à la fin du test.
            }
        }
    }

    /** L'adresse demandée reste en HTTPS : seul le dernier pas est détourné vers ce PC. */
    fun open(asked: URL): HttpURLConnection = URL("http://127.0.0.1:${server.localPort}${asked.file}").openConnection() as HttpURLConnection

    private fun serve(socket: Socket) {
        val input = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val line = input.readLine() ?: return
        val sent = generateSequence { input.readLine()?.takeIf { it.isNotEmpty() } }.associate { it.substringBefore(": ").lowercase() to it.substringAfter(": ") }
        val content = CharArray(sent["content-length"]?.toInt() ?: 0)
        var read = 0
        while (read < content.size) read += input.read(content, read, content.size - read).also { if (it < 0) return }
        requests += Request(line, sent, String(content).toByteArray(Charsets.ISO_8859_1).toString(Charsets.UTF_8))
        beforeAnswer()
        val bytes = (answer?.invoke() ?: body).toByteArray()
        try {
            socket.getOutputStream().apply {
                write("HTTP/1.1 $status X\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n$headers\r\n".toByteArray())
                write(bytes)
                flush()
            }
        } catch (_: SocketException) {
            // La demande a été annulée.
        }
    }

    override fun close() = server.close()
}
