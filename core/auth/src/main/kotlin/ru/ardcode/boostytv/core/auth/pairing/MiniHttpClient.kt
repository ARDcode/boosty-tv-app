package ru.ardcode.boostytv.core.auth.pairing

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Socket

/**
 * The other end of [MiniHttpServer]: one request over one ready connection.
 *
 * Not OkHttp: Android forbids it plain `http` unless the whole app allows it,
 * and there is no way to allow only home addresses. Everything else in the app
 * keeps being forced onto https.
 */
internal object MiniHttpClient {

    /** @throws IOException when the other side is not a readable HTTP server. */
    fun request(socket: Socket, host: String, method: String, path: String, body: String? = null): HttpResponse {
        val payload = body.orEmpty().toByteArray(Charsets.UTF_8)
        val head = buildString {
            append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
            append("Host: ").append(host).append("\r\n")
            append("Connection: close\r\n")
            if (body != null) {
                append("Content-Type: application/x-www-form-urlencoded\r\n")
                append("Content-Length: ").append(payload.size).append("\r\n")
            }
            append("\r\n")
        }
        socket.getOutputStream().apply {
            write(head.toByteArray(Charsets.US_ASCII) + payload)
            flush()
        }
        return read(socket.getInputStream())
    }

    private fun read(input: InputStream): HttpResponse {
        val received = ByteArrayOutputStream()
        val chunk = ByteArray(8 * 1024)
        var bodyStart = -1
        var length = -1
        while (bodyStart < 0 || length < 0 || received.size() < bodyStart + length) {
            val count = input.read(chunk)
            if (count == -1) break
            received.write(chunk, 0, count)
            if (received.size() > MAX_RESPONSE_BYTES) throw IOException("Response is too long")
            if (bodyStart < 0) {
                val text = received.toString(Charsets.ISO_8859_1.name())
                val end = text.indexOf(HEAD_END)
                if (end >= 0) {
                    bodyStart = end + HEAD_END.length
                    length = header(text.substring(0, end), "content-length")?.toIntOrNull() ?: -1
                }
            }
        }
        if (bodyStart < 0) throw IOException("No HTTP response")

        val bytes = received.toByteArray()
        val head = String(bytes, 0, bodyStart, Charsets.ISO_8859_1)
        val status = head.substringBefore("\r\n").split(' ').getOrNull(1)?.toIntOrNull()
            ?: throw IOException("No HTTP status")
        if (length > bytes.size - bodyStart) throw IOException("Incomplete HTTP response")
        val end = if (length < 0) bytes.size else bodyStart + length
        return HttpResponse(status, String(bytes, bodyStart, end - bodyStart, Charsets.UTF_8))
    }

    private fun header(head: String, name: String): String? = head.split("\r\n")
        .firstOrNull { it.startsWith("$name:", ignoreCase = true) }?.substringAfter(':')?.trim()

    private const val HEAD_END = "\r\n\r\n"
    private const val MAX_RESPONSE_BYTES = 512 * 1024
}
