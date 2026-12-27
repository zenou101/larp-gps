package com.larpgps.app.net

import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class Reply(val code: Int, val headers: Map<String, String>, val body: String) {
    fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, true) }?.value
}

/** Small HTTPS GET. Cancelling the caller drops the connection at once instead of waiting for a timeout. */
object Http {
    private const val MAX_BYTES = 16 * 1024 * 1024
    private val pool = Executors.newCachedThreadPool { Thread(it, "larp-http").apply { isDaemon = true } }

    suspend fun get(url: String, headers: Map<String, String>): Reply = suspendCancellableCoroutine { continuation ->
        require(url.startsWith("https://")) { "Only HTTPS is allowed" }
        val connection = URL(url).openConnection() as HttpURLConnection
        continuation.invokeOnCancellation { pool.execute { runCatching { connection.disconnect() } } }
        pool.execute {
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                headers.forEach(connection::setRequestProperty)
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else null
                val body = stream?.use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (out.size() + n > MAX_BYTES) throw IOException("Response is too large")
                        out.write(buffer, 0, n)
                    }
                    out.toString("UTF-8")
                }.orEmpty()
                val received = connection.headerFields.mapNotNull { (k, v) -> if (k == null) null else k to v.joinToString(",") }.toMap()
                if (continuation.isActive) continuation.resume(Reply(code, received, body))
            } catch (e: Exception) {
                if (continuation.isActive) continuation.resumeWithException(e as? IOException ?: IOException(e))
            } finally {
                connection.disconnect()
            }
        }
    }
}
