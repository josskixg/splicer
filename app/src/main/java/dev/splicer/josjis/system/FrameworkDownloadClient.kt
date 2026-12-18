package dev.splicer.josjis.system

import dev.splicer.josjis.domain.FrameworkItemState
import dev.splicer.josjis.domain.FrameworkKind
import dev.splicer.josjis.domain.MiniJson
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

internal object FrameworkDownloadClient {

    data class ResolveTarget(
        val url: String = "",
        val tag: String = "",
        val error: String = ""
    )

    fun resolveDownloadTarget(
        item: FrameworkItemState,
        arch: String,
        onProgress: (String) -> Unit
    ): ResolveTarget {
        val custom = item.customUrl.trim()
        if (custom.isNotEmpty()) {
            val normalized = RemoteUrlResolver.normalizeDirectUrl(custom)
            if (!normalized.startsWith("https://", true) && !normalized.startsWith("http://", true)) {
                return ResolveTarget(error = "Invalid URL scheme — use https:// or http://")
            }
            val ghApi = RemoteUrlResolver.parseGitHubReleaseApiFromUrl(normalized)
            if (ghApi != null) {
                onProgress("Querying custom GitHub release...")
                return queryGitHubAsset(ghApi, item.kind, arch)
            }
            return ResolveTarget(
                url = normalized,
                tag = RemoteUrlResolver.deriveVersionLabelFromUrl(normalized)
            )
        }

        val verInput = item.targetVersionInput.trim().ifBlank { "latest" }
        val isLatest = verInput.equals("latest", ignoreCase = true)
        val apiUrl = if (isLatest) {
            "https://api.github.com/repos/${item.kind.githubRepo}/releases/latest"
        } else {
            "https://api.github.com/repos/${item.kind.githubRepo}/releases/tags/$verInput"
        }
        onProgress("Querying ${item.kind.githubRepo} release metadata...")
        val apiRes = queryGitHubAsset(apiUrl, item.kind, arch)
        if (apiRes.url.isNotEmpty()) return apiRes

        val fallbackVer = if (isLatest) item.kind.defaultVersion else verInput
        if (isLatest && fallbackVer.isNotBlank()) {
            onProgress("Latest tag has no binary; trying ${item.kind.githubRepo} $fallbackVer...")
            val tagRes = queryGitHubAsset(
                "https://api.github.com/repos/${item.kind.githubRepo}/releases/tags/$fallbackVer",
                item.kind,
                arch
            )
            if (tagRes.url.isNotEmpty()) return tagRes
        }

        if (fallbackVer.isBlank()) {
            return ResolveTarget(error = apiRes.error.ifBlank { "No matching release found for ${item.kind.githubRepo}" })
        }
        val directUrl = when (item.kind) {
            FrameworkKind.FRIDA_SERVER ->
                "https://github.com/frida/frida/releases/download/$fallbackVer/frida-server-$fallbackVer-android-$arch.xz"
            FrameworkKind.FRIDA_INJECT ->
                "https://github.com/frida/frida/releases/download/$fallbackVer/frida-inject-$fallbackVer-android-$arch.xz"
            FrameworkKind.FRIDA_GADGET ->
                "https://github.com/frida/frida/releases/download/$fallbackVer/frida-gadget-$fallbackVer-android-$arch.so.xz"
            FrameworkKind.FRIDA_MOD ->
                "https://github.com/Ylarod/Florida/releases/download/$fallbackVer/florida-server-$fallbackVer-android-$arch.gz"
        }
        return ResolveTarget(url = directUrl, tag = fallbackVer)
    }

    private fun queryGitHubAsset(apiUrl: String, kind: FrameworkKind, arch: String): ResolveTarget = runCatching {
        val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Splicer-RuntimeManager/0.1")
        }
        val code = conn.responseCode
        if (code != 200) {
            conn.disconnect()
            return ResolveTarget(error = "GitHub API HTTP $code for ${kind.githubRepo} (specify tag, custom URL, or Import File)")
        }
        val json = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        parseReleaseAssetJson(json, kind, arch)
    }.getOrElse { ResolveTarget(error = "GitHub metadata error: ${it.message ?: "network error"}") }

    internal fun parseReleaseAssetJson(json: String, kind: FrameworkKind, arch: String): ResolveTarget {
        val root = MiniJson.parseObject(json)
        val tag = (root["tag_name"] as? String).orEmpty().ifBlank { kind.defaultVersion }
        val assets = root["assets"] as? List<*> ?: return ResolveTarget(error = "No release assets in ${kind.githubRepo} $tag")
        val role = kind.assetRole
        val archRegex = Regex("""android-${Regex.escape(arch.lowercase())}(?:\.|-|$)""")
        val match = assets.mapNotNull { it as? Map<*, *> }.firstOrNull { a ->
            val name = (a["name"] as? String).orEmpty().lowercase()
            val notArchiveBundle = !name.contains(".tar.") && !name.contains(".a.") && !name.endsWith(".a")
            val archOk = archRegex.containsMatchIn(name)
            val roleOk = name.contains(role)
            val extOk = name.endsWith(".xz") || name.endsWith(".gz") || name.endsWith(".zip") || name.endsWith(".so")
            notArchiveBundle && archOk && roleOk && extOk
        } ?: return ResolveTarget(error = "No matching $arch asset found in ${kind.githubRepo} $tag")
        val dl = match["browser_download_url"] as? String
            ?: return ResolveTarget(error = "Missing download URL for asset in $tag")
        return ResolveTarget(url = dl, tag = tag)
    }

    fun streamUrlToFile(urlStr: String, dst: File, onProgress: (String) -> Unit): String? = runCatching {
        var current = urlStr
        var redirects = 0
        var conn: HttpURLConnection
        while (true) {
            conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 12_000
                readTimeout = 25_000
                setRequestProperty("User-Agent", "Splicer-RuntimeManager/0.1")
            }
            val code = conn.responseCode
            if (code in 301..308 && redirects < 5) {
                current = conn.getHeaderField("Location") ?: break
                redirects++
                conn.disconnect()
            } else break
        }
        if (conn.responseCode !in 200..299) {
            val code = conn.responseCode
            conn.disconnect()
            return "HTTP $code from $urlStr"
        }
        val contentType = conn.contentType
        if (RemoteUrlResolver.looksLikeHtmlPayload(contentType, ByteArray(0), 0)) {
            conn.disconnect()
            return "URL returned an HTML webpage instead of a binary/archive — paste a direct asset or GitHub release link"
        }
        val total = conn.contentLengthLong
        var downloaded = 0L
        var lastHalfMb = -1L
        conn.inputStream.use { input ->
            FileOutputStream(dst).use { out ->
                val buf = ByteArray(16384)
                while (true) {
                    val r = input.read(buf)
                    if (r < 0) break
                    if (downloaded == 0L && r > 0 && RemoteUrlResolver.looksLikeHtmlPayload(contentType, buf, r)) {
                        conn.disconnect()
                        return "URL returned an HTML webpage instead of a binary/archive — paste a direct asset or GitHub release link"
                    }
                    out.write(buf, 0, r)
                    downloaded += r
                    val mark = downloaded / (512L * 1024L)
                    if (mark != lastHalfMb) {
                        lastHalfMb = mark
                        val dlMb = "%.1f".format(downloaded / (1024f * 1024f))
                        val totMb = if (total > 0L) " / ${"%.1f".format(total / (1024f * 1024f))} MB" else " MB"
                        onProgress("Downloading $dlMb$totMb...")
                    }
                }
            }
        }
        conn.disconnect()
        null
    }.getOrElse { "Download failed: ${it.message ?: "network error"}" }
}
