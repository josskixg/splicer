package dev.splicer.josjis.domain

import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class ParsedDeepLink(
    val host: String,
    val name: String = "",
    val targetPackage: String = "",
    val code: String = ""
)

/**
 * Pure parser for `splicer://` deep-links (testable on JVM without android.net.Uri).
 */
object SplicerDeepLinkParser {
    fun parse(rawUri: String): ParsedDeepLink? {
        val trimmed = rawUri.trim()
        if (!trimmed.startsWith("splicer://", ignoreCase = true)) return null
        val withoutScheme = trimmed.substring("splicer://".length)
        val qIdx = withoutScheme.indexOf('?')
        val host = (if (qIdx >= 0) withoutScheme.substring(0, qIdx) else withoutScheme).trim('/')
        if (host.isEmpty()) return null

        val params = mutableMapOf<String, String>()
        if (qIdx >= 0 && qIdx + 1 < withoutScheme.length) {
            withoutScheme.substring(qIdx + 1).split('&').forEach { pair ->
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    val k = decode(pair.substring(0, eq))
                    val v = decode(pair.substring(eq + 1))
                    params[k] = v
                }
            }
        }
        return ParsedDeepLink(
            host = host.lowercase(),
            name = params["name"].orEmpty(),
            targetPackage = params["target"].orEmpty(),
            code = params["code"].orEmpty()
        )
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, StandardCharsets.UTF_8.name()) }.getOrDefault(value)
}

/**
 * Bundles user scripts with Splicer runtime SDK assets after verifying HookScriptAnalyzer gate.
 */
object UnifiedScriptCompiler {
    data class BundleResult(
        val allowed: Boolean,
        val audit: ScriptAuditReport,
        val bundledSource: String,
        val reason: String
    )

    fun bundle(
        userCode: String,
        jscoreBootstrap: String,
        fridaCompat: String = "",
        jscoreGlobals: String = "",
        il2cppBridge: String = "",
        r2Agent: String = ""
    ): BundleResult {
        val audit = HookScriptAnalyzer.analyze(userCode)
        if (!audit.isClean) {
            return BundleResult(
                allowed = false,
                audit = audit,
                bundledSource = "",
                reason = "Blocked by HookScriptAnalyzer (${audit.findings.size} finding(s), score ${audit.score}/100)"
            )
        }
        val combined = buildString {
            appendLine("// === Splicer v0.1.0 Unified Dual-Mode Runtime Bundle ===")
            listOf(jscoreBootstrap, fridaCompat, jscoreGlobals, il2cppBridge, r2Agent)
                .filter { it.isNotBlank() }
                .forEach { chunk ->
                    appendLine(chunk.trim())
                    appendLine()
                }
            if (userCode.isNotBlank()) {
                appendLine("// === User Script ===")
                appendLine(userCode.trim())
            }
        }
        return BundleResult(
            allowed = true,
            audit = audit,
            bundledSource = combined,
            reason = "Bundled cleanly (${combined.length} chars)"
        )
    }

    fun bundleMultiple(
        scripts: List<SavedScriptItem>,
        jscoreBootstrap: String,
        fridaCompat: String = "",
        jscoreGlobals: String = "",
        il2cppBridge: String = "",
        r2Agent: String = ""
    ): BundleResult {
        if (scripts.isEmpty()) {
            val emptyAudit = HookScriptAnalyzer.analyze("")
            return BundleResult(false, emptyAudit, "", "No scripts selected to bundle")
        }
        for (item in scripts) {
            val audit = HookScriptAnalyzer.analyze(item.code)
            if (!audit.isClean) {
                return BundleResult(
                    allowed = false,
                    audit = audit,
                    bundledSource = "",
                    reason = "Blocked '${item.id}.js' (${audit.findings.size} finding(s), score ${audit.score}/100)"
                )
            }
        }
        val combined = buildString {
            appendLine("// === Splicer v0.1.0 Multi-Script Runtime Bundle (${scripts.size} scripts) ===")
            listOf(jscoreBootstrap, fridaCompat, jscoreGlobals, il2cppBridge, r2Agent)
                .filter { it.isNotBlank() }
                .forEach { chunk ->
                    appendLine(chunk.trim())
                    appendLine()
                }
            scripts.forEachIndexed { idx, item ->
                val cleanId = item.id.replace("\"", "")
                appendLine("// === [${idx + 1}/${scripts.size}] Script: $cleanId.js ===")
                appendLine("(function(__splicerScriptId) {")
                appendLine(item.code.trim())
                appendLine("})(\"${cleanId}\");")
                appendLine()
            }
        }
        val cleanAudit = HookScriptAnalyzer.analyze(scripts.joinToString("\n") { it.code })
        return BundleResult(
            allowed = true,
            audit = cleanAudit,
            bundledSource = combined,
            reason = "Bundled ${scripts.size} scripts cleanly (${combined.length} chars)"
        )
    }
}

/**
 * Persistent local Script Store backed by app-private storage (`filesDir/splicer_scripts`).
 */
class ScriptRepository(private val rootDir: File) {
    init {
        if (!rootDir.exists()) rootDir.mkdirs()
    }

    fun listScripts(): List<SavedScriptItem> {
        val files = rootDir.listFiles { f -> f.isFile && f.extension == "js" } ?: return emptyList()
        return files.map { f ->
            val raw = runCatching { f.readText(StandardCharsets.UTF_8) }.getOrDefault("")
            val lines = raw.lines()
            val target = lines.firstOrNull()?.removePrefix("// @target ")
                ?.takeIf { lines.firstOrNull()?.startsWith("// @target ") == true }
                .orEmpty()
            val body = if (target.isNotEmpty()) lines.drop(1).joinToString("\n") else raw
            SavedScriptItem(
                id = f.nameWithoutExtension,
                name = f.nameWithoutExtension.replace('_', ' '),
                targetPackage = target,
                code = body,
                updatedAtMs = f.lastModified()
            )
        }.sortedByDescending { it.updatedAtMs }
    }

    fun saveScript(name: String, targetPackage: String, code: String): SavedScriptItem {
        val safeId = sanitizeId(name)
        val file = File(rootDir, "$safeId.js")
        val content = if (targetPackage.isNotBlank()) "// @target $targetPackage\n$code" else code
        file.writeText(content, StandardCharsets.UTF_8)
        return SavedScriptItem(
            id = safeId,
            name = name.ifBlank { safeId },
            targetPackage = targetPackage,
            code = code,
            updatedAtMs = file.lastModified()
        )
    }

    fun deleteScript(id: String): Boolean {
        val safeId = sanitizeId(id)
        val file = File(rootDir, "$safeId.js")
        return file.exists() && file.delete()
    }

    fun renameScript(oldId: String, newName: String): SavedScriptItem? {
        val existing = listScripts().firstOrNull { it.id == oldId } ?: return null
        val saved = saveScript(newName, existing.targetPackage, existing.code)
        if (saved.id != oldId) {
            deleteScript(oldId)
        }
        return saved
    }

    fun createBlankScript(name: String, targetPackage: String): SavedScriptItem {
        val label = targetPackage.ifBlank { "global" }
        val starter = buildString {
            appendLine("// Splicer Dual-Mode Script (jscore + Frida)")
            appendLine("console.log(\"[splicer] attached target=$label env=\" + Splicer.host.abi);")
            appendLine("Splicer.bus.attach(\"java.io.File.exists\", \"audit_probe\", 10);")
        }.trimEnd()
        return saveScript(name, targetPackage, starter)
    }

    private fun sanitizeId(raw: String): String {
        val cleaned = raw.lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "_")
            .trim('_')
            .take(40)
        return cleaned.ifEmpty { "script_${System.currentTimeMillis() % 100000}" }
    }
}
