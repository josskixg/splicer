package dev.splicer.josjis.system

import dev.splicer.josjis.domain.ImportedScriptPayload
import dev.splicer.josjis.domain.ScriptStorageIo
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Pure JVM URL normalization, GitHub release/blob URL rewriting,
 * HTML guard, and bounded `.js` script fetcher.
 */
internal object RemoteUrlResolver {

    private val ghBlobRegex = Regex("""^https?://github\.com/([^/]+)/([^/]+)/blob/(.+)$""", RegexOption.IGNORE_CASE)
    private val gistUrlRegex = Regex("""^https?://gist\.github\.com/(?:([^/#?]+)/)?([0-9a-fA-F]{16,40})/?(?:#([A-Za-z0-9_.-]+))?$""", RegexOption.IGNORE_CASE)
    private val gistRawIdRegex = Regex("""/([0-9a-fA-F]{8,40})/raw""")
    private val apiReleaseRegex = Regex("""^https?://api\.github\.com/repos/([^/]+)/([^/]+)/releases(?:/.*)?$""", RegexOption.IGNORE_CASE)
    private val ghTagRegex = Regex("""^https?://github\.com/([^/]+)/([^/?#]+)/releases/tag/([^/?#]+)/?$""", RegexOption.IGNORE_CASE)
    private val ghRepoOrReleasesRegex = Regex("""^https?://github\.com/([^/]+)/([^/?#]+)(?:/releases(?:/latest)?)?/?$""", RegexOption.IGNORE_CASE)
    private val semVerRegex = Regex("""v?\d+\.\d+\.\d+(?:-[A-Za-z0-9._]+)?""")

    fun normalizeDirectUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trim('"', '\'')
        if (trimmed.isEmpty()) return ""
        val blobMatch = ghBlobRegex.matchEntire(trimmed)
        if (blobMatch != null) {
            val (owner, repo, rest) = blobMatch.destructured
            return "https://raw.githubusercontent.com/$owner/$repo/$rest"
        }
        val gistMatch = gistUrlRegex.matchEntire(trimmed)
        if (gistMatch != null && !trimmed.lowercase().contains("/raw")) {
            val (user, id, _) = gistMatch.destructured
            return if (user.isNotBlank()) "https://gist.github.com/$user/$id/raw"
            else "https://gist.github.com/$id/raw"
        }
        return trimmed
    }

    internal fun deriveScriptNameFromUrl(rawUrl: String, resolvedUrl: String): String {
        val frag = rawUrl.substringAfter('#', "").trim()
        if (frag.startsWith("file-", ignoreCase = true) && frag.length > 5) {
            val body = frag.substring(5)
            return if (body.endsWith("-js", ignoreCase = true)) "${body.dropLast(3)}.js" else "$body.js"
        }
        val lastSeg = runCatching { URL(resolvedUrl).path.substringAfterLast('/') }.getOrDefault("")
        if (lastSeg.isBlank() || lastSeg.equals("raw", ignoreCase = true)) {
            val gistMatch = gistUrlRegex.matchEntire(rawUrl.trim().trim('"', '\''))
            val hexId = gistMatch?.groupValues?.getOrNull(2)
                ?: gistRawIdRegex.find(resolvedUrl)?.groupValues?.getOrNull(1)
            return if (!hexId.isNullOrBlank()) "gist_${hexId.take(8)}.js" else "remote_script.js"
        }
        return lastSeg
    }

    fun parseGitHubReleaseApiFromUrl(url: String): String? {
        val clean = url.trim()
        if (clean.isEmpty()) return null
        val lower = clean.lowercase()
        if (lower.contains("/releases/download/") || lower.contains("raw.githubusercontent.com")) {
            return null
        }
        if (apiReleaseRegex.matches(clean)) return clean
        ghTagRegex.matchEntire(clean)?.let { m ->
            val (owner, repo, tag) = m.destructured
            return "https://api.github.com/repos/$owner/$repo/releases/tags/$tag"
        }
        ghRepoOrReleasesRegex.matchEntire(clean)?.let { m ->
            val (owner, repo) = m.destructured
            return "https://api.github.com/repos/$owner/$repo/releases/latest"
        }
        return null
    }

    fun deriveVersionLabelFromUrl(url: String): String {
        val path = runCatching { URL(url).path }.getOrDefault(url)
        val ver = semVerRegex.find(path)?.value
        if (!ver.isNullOrBlank()) return ver.take(32)
        val seg = path.substringAfterLast('/').substringBefore('?')
            .removeSuffix(".xz")
            .removeSuffix(".gz")
            .removeSuffix(".zip")
            .removeSuffix(".so")
            .replace(Regex("[^A-Za-z0-9._-]+"), "_")
            .trim('_')
        return seg.take(24).ifBlank { "custom-url" }
    }

    fun looksLikeHtmlPayload(contentType: String?, headBytes: ByteArray, len: Int): Boolean {
        if (contentType?.lowercase()?.contains("text/html") == true) return true
        val n = minOf(len, headBytes.size, 96)
        if (n <= 0) return false
        val head = String(headBytes, 0, n, StandardCharsets.UTF_8).trimStart().lowercase()
        return head.startsWith("<!doctype html") || head.startsWith("<html")
    }

    fun fetchScriptFromUrl(
        rawUrl: String,
        customName: String = "",
        defaultTarget: String = ""
    ): Result<ImportedScriptPayload> = runCatching {
        val normalized = normalizeDirectUrl(rawUrl)
        require(normalized.startsWith("https://", true) || normalized.startsWith("http://", true)) {
            "Use an https:// or http:// URL"
        }
        var current = normalized
        var redirects = 0
        var conn: HttpURLConnection
        while (true) {
            conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("User-Agent", "Splicer-RuntimeManager/0.1")
            }
            val code = conn.responseCode
            if (code in 301..308 && redirects < 5) {
                current = conn.getHeaderField("Location") ?: break
                redirects++
                conn.disconnect()
            } else break
        }
        val statusCode = conn.responseCode
        if (statusCode !in 200..299) {
            conn.disconnect()
            error("HTTP $statusCode from $current")
        }
        val contentType = conn.contentType
        val bytes = conn.inputStream.use { readUpTo(it, ScriptStorageIo.MAX_SCRIPT_BYTES + 1) }
        conn.disconnect()
        if (looksLikeHtmlPayload(contentType, bytes, bytes.size)) {
            error("URL returned an HTML webpage instead of a .js script — paste a raw .js link")
        }
        val displayName = customName.trim().ifBlank { deriveScriptNameFromUrl(rawUrl, current) }
        ScriptStorageIo.validateAndNormalizeJsPayload(displayName, bytes, defaultTarget).getOrThrow()
    }

    private fun readUpTo(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val n = input.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }
}
