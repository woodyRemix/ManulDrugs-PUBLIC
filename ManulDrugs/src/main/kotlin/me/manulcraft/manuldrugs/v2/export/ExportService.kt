package me.manulcraft.manuldrugs.v2.export

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.bukkit.Bukkit
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Minimal HTTP exporter for admin CSV downloads.
 * Generates a random token and serves the content at /md-exports/<token>
 */
class ExportService(private val plugin: JavaPlugin) {

    data class ExportLink(
        val token: String,
        val filename: String,
        val url: String,
        val expiresAtMs: Long,
        val filePath: String
    )

    private data class Entry(
        val token: String,
        val filename: String,
        val contentType: String,
        val bytes: ByteArray,
        val createdAtMs: Long,
        val expiresAtMs: Long
    )

    private val rng = SecureRandom()
    private val entries = ConcurrentHashMap<String, Entry>()
    private var server: HttpServer? = null

    private val exportsDir: File by lazy {
        plugin.dataFolder.resolve("exports").also { if (!it.exists()) it.mkdirs() }
    }

    fun start() {
        if (!plugin.config.getBoolean("exports.enabled", true)) return
        if (server != null) return

        val bind = plugin.config.getString("exports.bind", "0.0.0.0") ?: "0.0.0.0"
        val port = plugin.config.getInt("exports.port", 8765)
        val addr = InetSocketAddress(bind, port)

        try {
            val s = HttpServer.create(addr, 0)
            s.executor = Executors.newCachedThreadPool()
            s.createContext("/md-exports") { ex -> handle(ex) }
            s.start()
            server = s

            // Cleanup task
            val periodTicks = 20L * 30L
            Bukkit.getScheduler().runTaskTimer(plugin, Runnable { cleanupExpired() }, periodTicks, periodTicks)
            plugin.logger.info("ExportService started on $bind:$port (path /md-exports/<token>)")
        } catch (e: java.net.BindException) {
            plugin.logger.warning("Failed to start ExportService: port $port is already in use. Export functionality will be disabled.")
            plugin.logger.warning("To fix this, either:")
            plugin.logger.warning("  1. Stop the process using port $port")
            plugin.logger.warning("  2. Change the port in config.yml (exports.port)")
            plugin.logger.warning("  3. Disable exports in config.yml (exports.enabled: false)")
            server = null
        } catch (e: Exception) {
            plugin.logger.severe("Failed to start ExportService: ${e.message}")
            plugin.logger.severe("Export functionality will be disabled.")
            e.printStackTrace()
            server = null
        }
    }

    fun stop() {
        server?.stop(0)
        server = null
        entries.clear()
    }

    fun createCsvExport(filenamePrefix: String, csv: String): ExportLink {
        val ttlSeconds = plugin.config.getLong("exports.ttlSeconds", 15 * 60L)
        val now = System.currentTimeMillis()
        val expiresAt = now + ttlSeconds * 1000L
        val token = randomToken(24)
        val safePrefix = filenamePrefix.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(48)
        val filename = "${safePrefix}_${now}.csv"
        val bytes = csv.toByteArray(StandardCharsets.UTF_8)

        val entry = Entry(
            token = token,
            filename = filename,
            contentType = "text/csv; charset=utf-8",
            bytes = bytes,
            createdAtMs = now,
            expiresAtMs = expiresAt
        )
        entries[token] = entry

        // Save to disk as fallback
        val outFile = exportsDir.resolve("${token}_$filename")
        runCatching { outFile.writeBytes(bytes) }

        val url = buildUrl(token)
        return ExportLink(
            token = token,
            filename = filename,
            url = url,
            expiresAtMs = expiresAt,
            filePath = outFile.absolutePath
        )
    }

    private fun buildUrl(token: String): String {
        val baseUrl = plugin.config.getString("exports.baseUrl")?.trim()?.trimEnd('/')
        if (!baseUrl.isNullOrBlank()) return "$baseUrl/md-exports/$token"

        val port = plugin.config.getInt("exports.port", 8765)
        val ip = runCatching { Bukkit.getServer().ip }.getOrNull().orEmpty()
        val host = if (ip.isBlank()) "localhost" else ip
        return "http://$host:$port/md-exports/$token"
    }

    private fun handle(ex: HttpExchange) {
        try {
            if (ex.requestMethod.uppercase() != "GET") {
                ex.sendResponseHeaders(405, -1)
                return
            }
            val rawPath = ex.requestURI.path ?: ""
            // Expect: /md-exports/<token>
            val parts = rawPath.split("/").filter { it.isNotBlank() }
            val token = parts.getOrNull(1)?.let { URLDecoder.decode(it, "UTF-8") }
            if (token.isNullOrBlank()) {
                ex.sendResponseHeaders(400, -1)
                return
            }

            val entry = entries[token]
            if (entry == null || entry.expiresAtMs <= System.currentTimeMillis()) {
                ex.sendResponseHeaders(404, -1)
                return
            }

            ex.responseHeaders.add("Content-Type", entry.contentType)
            ex.responseHeaders.add("Content-Disposition", "attachment; filename=\"${entry.filename}\"")
            ex.sendResponseHeaders(200, entry.bytes.size.toLong())
            ex.responseBody.use { it.write(entry.bytes) }
        } catch (_: Throwable) {
            runCatching { ex.sendResponseHeaders(500, -1) }
        } finally {
            runCatching { ex.close() }
        }
    }

    private fun cleanupExpired() {
        val now = System.currentTimeMillis()
        val it = entries.entries.iterator()
        while (it.hasNext()) {
            val e = it.next().value
            if (e.expiresAtMs <= now) it.remove()
        }
    }

    private fun randomToken(len: Int): String {
        val alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val sb = StringBuilder(len)
        for (i in 0 until len) {
            sb.append(alphabet[rng.nextInt(alphabet.length)])
        }
        return sb.toString()
    }
}


