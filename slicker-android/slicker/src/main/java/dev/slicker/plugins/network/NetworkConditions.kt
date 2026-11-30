package dev.slicker.plugins.network

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.Source
import okio.buffer
import org.json.JSONObject
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.random.Random

/** Network conditions set from the desktop: delay, bandwidth limit, random failures, offline. */
internal data class NetworkConditions(
    val latencyMs: Long = 0,
    val bandwidthKbps: Int = 0, // KB/s, 0 = unlimited
    val failurePercent: Int = 0,
    val failureType: String = "timeout", // timeout, no_connection, http_500, http_503
    val offline: Boolean = false,
    val hosts: List<String> = emptyList(), // empty = all hosts
) {
    val active get() = latencyMs > 0 || bandwidthKbps > 0 || failurePercent > 0 || offline

    fun appliesTo(request: Request) = hosts.isEmpty() || hosts.any { request.url.host.contains(it, ignoreCase = true) }

    /** Called before the request goes out: waits, then may fail it (exception or fake response). */
    fun before(request: Request): Response? {
        if (offline) throw UnknownHostException("Offline (Slicker network conditions): ${request.url.host}")
        if (latencyMs > 0) Thread.sleep(latencyMs)
        if (failurePercent > 0 && Random.nextInt(100) < failurePercent) {
            return when (failureType) {
                "no_connection" -> throw ConnectException("Failed to connect to ${request.url.host} (Slicker network conditions)")
                "http_500" -> errorResponse(request, 500, "Internal Server Error")
                "http_503" -> errorResponse(request, 503, "Service Unavailable")
                else -> throw SocketTimeoutException("timeout (Slicker network conditions)")
            }
        }
        return null
    }

    /** Slows the response body down to [bandwidthKbps]. */
    fun throttle(response: Response): Response {
        val body = response.body ?: return response
        if (bandwidthKbps <= 0) return response
        val bytesPerSecond = bandwidthKbps * 1024L
        val source = object : ForwardingSource(body.source()) {
            override fun read(sink: Buffer, byteCount: Long): Long {
                // Read at most ~100 ms worth of data, then wait that long.
                val chunk = minOf(byteCount, maxOf(1L, bytesPerSecond / 10))
                val start = System.nanoTime()
                val read = super.read(sink, chunk)
                if (read > 0) {
                    val wantedNanos = read * 1_000_000_000L / bytesPerSecond
                    val spent = System.nanoTime() - start
                    if (wantedNanos > spent) Thread.sleep((wantedNanos - spent) / 1_000_000)
                }
                return read
            }
        }
        val throttled: ResponseBody = (source as Source).buffer().asResponseBody(body.contentType(), body.contentLength())
        return response.newBuilder().body(throttled).build()
    }

    private fun errorResponse(request: Request, code: Int, message: String): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("$message (Slicker network conditions)")
        .header("Content-Type", "application/json")
        .body("""{"error":"$message","source":"Slicker network conditions"}""".toResponseBody("application/json".toMediaType()))
        .sentRequestAtMillis(System.currentTimeMillis())
        .receivedResponseAtMillis(System.currentTimeMillis())
        .build()

    companion object {
        fun parse(json: JSONObject): NetworkConditions {
            if (!json.optBoolean("enabled", true)) return NetworkConditions()
            val hosts = json.optString("hosts").split(',', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() }
            return NetworkConditions(
                latencyMs = json.optLong("latencyMs").coerceIn(0, 120_000),
                bandwidthKbps = json.optInt("bandwidthKbps").coerceAtLeast(0),
                failurePercent = json.optInt("failurePercent").coerceIn(0, 100),
                failureType = json.optString("failureType", "timeout"),
                offline = json.optBoolean("offline"),
                hosts = hosts,
            )
        }
    }
}

