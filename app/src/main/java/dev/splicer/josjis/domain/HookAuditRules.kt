package dev.splicer.josjis.domain

data class IndexedScriptLine(
    val number: Int,
    val raw: String,
    val code: String,
    val insideHookCallback: Boolean
)

class ScriptScanContext(script: String) {
    val rawLines: List<String> = script.lines()
    val lines: List<IndexedScriptLine>
    val hookTargets: Map<String, List<Int>>
    val totalHooks: Int

    init {
        val implRegex = Regex("""([A-Za-z0-9_$\[\]"'().]+?)\.implementation\s*=""")
        val parsed = ArrayList<IndexedScriptLine>(rawLines.size)
        val targets = LinkedHashMap<String, MutableList<Int>>()

        var braceDepth = 0
        var activeImplDepth: Int? = null
        var count = 0

        rawLines.forEachIndexed { idx, raw ->
            val lineNo = idx + 1
            val stripped = raw.substringBefore("//").trim()
            val match = implRegex.find(stripped)
            if (match != null) {
                count++
                val normalized = normalizeHookTarget(match.groupValues[1])
                targets.getOrPut(normalized) { ArrayList() }.add(lineNo)
                if (activeImplDepth == null) activeImplDepth = braceDepth
            }

            parsed.add(
                IndexedScriptLine(
                    number = lineNo,
                    raw = raw,
                    code = stripped,
                    insideHookCallback = activeImplDepth != null && match == null
                )
            )

            for (ch in stripped) {
                if (ch == '{') braceDepth++
                else if (ch == '}') {
                    braceDepth = (braceDepth - 1).coerceAtLeast(0)
                    if (activeImplDepth != null && braceDepth <= activeImplDepth!!) {
                        activeImplDepth = null
                    }
                }
            }
        }

        lines = parsed
        hookTargets = targets
        totalHooks = count
    }

    companion object {
        fun normalizeHookTarget(raw: String): String {
            val cleaned = raw.replace(" ", "")
            val useMatch = Regex("""Java\.use\(["']([^"']+)["']\)\.(.+)""").find(cleaned)
            if (useMatch != null) {
                return "${useMatch.groupValues[1].substringAfterLast('.')}.${useMatch.groupValues[2]}"
            }
            return cleaned
        }
    }
}

/**
 * Specification / Rule Pattern for static Frida/JsHook script verification.
 */
fun interface HookAuditRule {
    fun evaluate(ctx: ScriptScanContext): List<ScriptFinding>
}

object DuplicateHookOverwriteRule : HookAuditRule {
    override fun evaluate(ctx: ScriptScanContext): List<ScriptFinding> =
        ctx.hookTargets.filter { it.value.size > 1 }.map { (target, locs) ->
            ScriptFinding(
                severity = FindingSeverity.CRITICAL,
                code = "DUPLICATE_HOOK_OVERWRITE",
                line = locs.last(),
                summary = "`$target` is overwritten ${locs.size}x (lines ${locs.joinToString(", ")}); earlier hook logic is lost.",
                recommendation = "Route all listeners for `$target` through a single unified chained dispatcher."
            )
        }
}

object DexClassLeakInCallbackRule : HookAuditRule {
    private val regRegex = Regex("""Java\.registerClass\s*\(""")

    override fun evaluate(ctx: ScriptScanContext): List<ScriptFinding> =
        ctx.lines.filter { it.insideHookCallback && regRegex.containsMatchIn(it.code) }.map { line ->
            ScriptFinding(
                severity = FindingSeverity.CRITICAL,
                code = "DEX_CLASS_LEAK_IN_CALLBACK",
                line = line.number,
                summary = "`Java.registerClass` inside an `.implementation` callback leaks a new DEX class on every call.",
                recommendation = "Hoist `Java.registerClass` outside the hook and reuse a cached proxy instance."
            )
        }
}

object StaticRegisterClassNameRule : HookAuditRule {
    private val regRegex = Regex("""Java\.registerClass\s*\(""")
    private val nameRegex = Regex("""name\s*:\s*["']([A-Za-z0-9_.]+)["']\s*[,}]""")

    override fun evaluate(ctx: ScriptScanContext): List<ScriptFinding> {
        val out = ArrayList<ScriptFinding>()
        for (line in ctx.lines) {
            if (!regRegex.containsMatchIn(line.code)) continue
            val idx = line.number - 1
            val window = ctx.rawLines.subList(idx, (idx + 5).coerceAtMost(ctx.rawLines.size))
                .joinToString(" ") { it.substringBefore("//") }
            val match = nameRegex.find(window)
            if (match != null && !window.contains("+") && !window.contains("unique") && !window.contains("uuid")) {
                out.add(
                    ScriptFinding(
                        severity = FindingSeverity.WARNING,
                        code = "STATIC_REGISTER_CLASS_NAME",
                        line = line.number,
                        summary = "Static class name `${match.groupValues[1]}` throws `Class already registered` on script reload.",
                        recommendation = "Append a session-unique suffix or guard behind an idempotent cache."
                    )
                )
            }
        }
        return out
    }
}

object PosixNativeFootgunRule : HookAuditRule {
    private val negReplaceRegex = Regex("""\.replace\(\s*-\d+\s*\)""")

    override fun evaluate(ctx: ScriptScanContext): List<ScriptFinding> {
        val out = ArrayList<ScriptFinding>()
        for (line in ctx.lines) {
            if (line.code.contains("a[0] = ptr(0)") || line.code.contains("args[0] = ptr(0)")) {
                out.add(
                    ScriptFinding(
                        severity = FindingSeverity.CRITICAL,
                        code = "DLOPEN_NULL_MAIN_HANDLE",
                        line = line.number,
                        summary = "Rewriting `dlopen` path to `ptr(0)` (`NULL`) returns the main executable handle in POSIX.",
                        recommendation = "Redirect to a non-existent path string or override `onLeave` return value to `ptr(0)`."
                    )
                )
            }
            if (negReplaceRegex.containsMatchIn(line.code)) {
                out.add(
                    ScriptFinding(
                        severity = FindingSeverity.WARNING,
                        code = "RAW_NEGATIVE_RETVAL_REPLACE",
                        line = line.number,
                        summary = "Passing a raw negative integer to `retval.replace(-1)` fails on strict pointer bridges.",
                        recommendation = "Wrap signed native return values explicitly with `ptr(-1)`."
                    )
                )
            }
        }
        return out
    }
}

object SecurityAndHotPathRule : HookAuditRule {
    override fun evaluate(ctx: ScriptScanContext): List<ScriptFinding> {
        val out = ArrayList<ScriptFinding>()
        for ((target, locs) in ctx.hookTargets) {
            if (target.endsWith("String.contains") || target.endsWith("System.nanoTime")) {
                out.add(
                    ScriptFinding(
                        severity = FindingSeverity.WARNING,
                        code = "HOT_PATH_HOOK",
                        line = locs.first(),
                        summary = "Global hot-path hook on `$target` causes heavy JNI bridge overhead.",
                        recommendation = "Replace with targeted I/O or caller-scoped hooks."
                    )
                )
            }
        }
        for (line in ctx.lines) {
            if (line.code.contains("0.0.0.0")) {
                out.add(
                    ScriptFinding(
                        severity = FindingSeverity.CRITICAL,
                        code = "UNSAFE_WILDCARD_BIND",
                        line = line.number,
                        summary = "Wildcard bind `0.0.0.0` exposes control endpoints across the local network.",
                        recommendation = "Bind control/MCP listeners strictly to `127.0.0.1` and tunnel via `adb forward`."
                    )
                )
            }
        }
        return out
    }
}

object UnbundledEsModuleRule : HookAuditRule {
    private val esmRegex = Regex("""^\s*(?:import\s+.+\s+from\s+['"]|import\s+['"]|export\s+(?:default|class|function|const|let|var|\{))""")

    override fun evaluate(ctx: ScriptScanContext): List<ScriptFinding> {
        val hit = ctx.lines.firstOrNull { esmRegex.containsMatchIn(it.code) } ?: return emptyList()
        return listOf(
            ScriptFinding(
                severity = FindingSeverity.WARNING,
                code = "ESM_UNBUNDLED_MODULE",
                line = hit.number,
                summary = "ES module import/export detected; standalone injection requires bundling (e.g. frida-compile).",
                recommendation = "Bundle relative ES imports into a single IIFE/CommonJS script before running."
            )
        )
    }
}
