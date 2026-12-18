package dev.splicer.josjis.domain

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebView
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class JsSandboxResult(
    val ok: Boolean,
    val logs: List<String> = emptyList(),
    val returnValue: String = "",
    val drawPrimitivesJson: String = "[]",
    val busNodesCount: Int = 0,
    val error: String = ""
)

/**
 * Pure Kotlin evaluator for JVM unit tests and deterministic offline checks.
 * Always enforces HookScriptAnalyzer before inspecting or evaluating script actions.
 */
object JvmJsQuickEvaluator {
    private val attachRegex = Regex("""Splicer\.bus\.attach\(\s*["']([^"']+)["']\s*,\s*["']([^"']+)["']""")
    private val javaImplRegex = Regex("""([A-Za-z0-9_$.()\[\]"']+)\.implementation\s*=""")
    private val interceptorRegex = Regex("""Interceptor\.attach\(""")
    private val r2Regex = Regex("""r2\.translateToMcp\(\s*["']([^"']+)["']\s*\)""")
    private val rectRegex = Regex("""moddraw\.rect\(\s*([-\d.]+)\s*,\s*([-\d.]+)\s*,\s*([-\d.]+)\s*,\s*([-\d.]+)""")
    private val circleRegex = Regex("""moddraw\.circle\(\s*([-\d.]+)\s*,\s*([-\d.]+)\s*,\s*([-\d.]+)""")
    private val lineRegex = Regex("""moddraw\.line\(\s*([-\d.]+)\s*,\s*([-\d.]+)\s*,\s*([-\d.]+)\s*,\s*([-\d.]+)""")
    private val textRegex = Regex("""moddraw\.text\(\s*([-\d.]+)\s*,\s*([-\d.]+)\s*,\s*["']([^"']*)["']""")

    fun evaluate(userCode: String): JsSandboxResult {
        val audit = HookScriptAnalyzer.analyze(userCode)
        if (!audit.isClean) {
            return JsSandboxResult(
                ok = false,
                error = "Execution blocked: CRITICAL audit finding (${audit.findings.first().code})"
            )
        }

        val logs = ArrayList<String>()
        var busCount = 0
        attachRegex.findAll(userCode).forEach { m ->
            busCount++
            logs.add("bus.attach(${m.groupValues[1]}, ${m.groupValues[2]})")
        }
        javaImplRegex.findAll(userCode).forEach { m ->
            busCount++
            logs.add("java.implementation(${m.groupValues[1]})")
        }
        interceptorRegex.findAll(userCode).forEach {
            busCount++
            logs.add("Interceptor.attach(...)")
        }
        r2Regex.findAll(userCode).forEach { m ->
            logs.add("r2.translateToMcp(${m.groupValues[1]})")
        }

        val primitives = ArrayList<String>()
        rectRegex.findAll(userCode).forEach { m ->
            primitives.add(
                """{"kind":"rect","x":${m.groupValues[1]},"y":${m.groupValues[2]},"x2":${m.groupValues[3]},"y2":${m.groupValues[4]},"radius":0,"color":"#00E5FF","label":"rect"}"""
            )
        }
        lineRegex.findAll(userCode).forEach { m ->
            primitives.add(
                """{"kind":"line","x":${m.groupValues[1]},"y":${m.groupValues[2]},"x2":${m.groupValues[3]},"y2":${m.groupValues[4]},"radius":0,"color":"#00E5FF","label":"line"}"""
            )
        }
        circleRegex.findAll(userCode).forEach { m ->
            primitives.add(
                """{"kind":"circle","x":${m.groupValues[1]},"y":${m.groupValues[2]},"x2":0,"y2":0,"radius":${m.groupValues[3]},"color":"#FFB020","label":"circle"}"""
            )
        }
        textRegex.findAll(userCode).forEach { m ->
            val lbl = m.groupValues[3].replace("\"", "\\\"")
            primitives.add(
                """{"kind":"text","x":${m.groupValues[1]},"y":${m.groupValues[2]},"x2":0,"y2":0,"radius":0,"color":"#F0F6FC","label":"$lbl"}"""
            )
        }
        if (primitives.isNotEmpty()) {
            logs.add("moddraw.flush() -> ${primitives.size} primitive(s)")
        }

        val drawJson = "[${primitives.joinToString(",")}]"
        return JsSandboxResult(
            ok = true,
            logs = logs.ifEmpty { listOf("Evaluated cleanly (no side-effects)") },
            returnValue = "ok",
            drawPrimitivesJson = drawJson,
            busNodesCount = busCount
        )
    }
}

/**
 * Isolated in-process WebView JS sandbox running bundled jscore/il2cpp/r2 scripts
 * with file/content/network access disabled. Never touches external processes.
 */
class WebViewJsSandboxEngine(private val context: Context) {

    private var cachedWebView: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun execute(
        userCode: String,
        jscoreBootstrap: String,
        fridaCompat: String = "",
        jscoreGlobals: String = "",
        il2cppBridge: String = "",
        r2Agent: String = "",
        hostContextJson: String = "{}"
    ): JsSandboxResult {
        val prep = withContext(Dispatchers.Default) {
            val audit = HookScriptAnalyzer.analyze(userCode)
            if (!audit.isClean) {
                return@withContext null to JsSandboxResult(
                    ok = false,
                    error = "Execution blocked: CRITICAL audit finding (${audit.findings.first().code})"
                )
            }
            val bundled = UnifiedScriptCompiler.bundle(
                userCode = "",
                jscoreBootstrap = jscoreBootstrap,
                fridaCompat = fridaCompat,
                jscoreGlobals = jscoreGlobals,
                il2cppBridge = il2cppBridge,
                r2Agent = r2Agent
            ).bundledSource
            buildHarnessScript(bundled, userCode, hostContextJson) to null
        }
        prep.second?.let { return it }
        val wrapped = prep.first!!

        val rawOut = withContext(Dispatchers.Main) {
            withTimeoutOrNull(10_000L) {
                val webView = cachedWebView ?: WebView(context).apply {
                    settings.apply {
                        javaScriptEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        blockNetworkLoads = true
                        domStorageEnabled = false
                    }
                    cachedWebView = this
                }
                suspendCancellableCoroutine<String?> { cont ->
                    webView.evaluateJavascript(wrapped) { value ->
                        if (cont.isActive) cont.resume(value)
                    }
                }
            }
        } ?: return JsSandboxResult(ok = false, error = "JS Sandbox timed out after 10000 ms")

        return parseHarnessPayload(rawOut)
    }

    private fun buildHarnessScript(
        sdkBundle: String,
        userCode: String,
        hostContextJson: String
    ): String {
        val escapedUser = quoteJsString(userCode)
        val safeCtx = hostContextJson.ifBlank { "{}" }
        return """
            (function() {
                globalThis.__SPLICER_JSCORE_READY__ = false;
                globalThis.__SPLICER_FRIDA_READY__ = false;
                globalThis.__SPLICER_GLOBALS_READY__ = false;
                globalThis.__SPLICER_IL2CPP_READY__ = false;
                globalThis.__SPLICER_R2_READY__ = false;
                globalThis.__SPLICER_HOST_CTX__ = $safeCtx;
                const __logs = [];
                const __origLog = console.log;
                const __origWarn = console.warn;
                const __origErr = console.error;
                console.log = function() { __logs.push(Array.from(arguments).map(String).join(" ")); };
                console.warn = function() { __logs.push("[WARN] " + Array.from(arguments).map(String).join(" ")); };
                console.error = function() { __logs.push("[ERR] " + Array.from(arguments).map(String).join(" ")); };
                let __ok = true;
                let __ret = "";
                let __err = "";
                try {
                    $sdkBundle
                    const __fn = new Function($escapedUser);
                    const __val = __fn();
                    __ret = (__val === undefined) ? "undefined" : String(__val);
                } catch (e) {
                    __ok = false;
                    __err = (e && e.message) ? String(e.message) : String(e);
                } finally {
                    console.log = __origLog;
                    console.warn = __origWarn;
                    console.error = __origErr;
                }
                const __draw = (globalThis.moddraw && typeof globalThis.moddraw.flush === "function")
                    ? globalThis.moddraw.flush()
                    : [];
                const __busCount = (globalThis.Splicer && globalThis.Splicer.bus)
                    ? globalThis.Splicer.bus.snapshot().length
                    : 0;
                return JSON.stringify({
                    ok: __ok,
                    logs: __logs,
                    returnValue: __ret,
                    drawPrimitives: __draw,
                    busNodesCount: __busCount,
                    error: __err
                });
            })();
        """.trimIndent()
    }

    private fun parseHarnessPayload(rawEval: String): JsSandboxResult {
        val unwrapped = (MiniJson.parse(rawEval) as? String) ?: rawEval
        val obj = MiniJson.parseObject(unwrapped)
        if (obj.isEmpty()) {
            return JsSandboxResult(ok = false, error = "Unexpected sandbox return: $rawEval")
        }
        val logs = (obj["logs"] as? List<*>)?.map { it.toString() } ?: emptyList()
        val drawList = obj["drawPrimitives"] as? List<*> ?: emptyList<Any?>()
        val drawJson = encodePrimitiveListJson(drawList)
        return JsSandboxResult(
            ok = obj.bool("ok"),
            logs = logs,
            returnValue = obj.str("returnValue"),
            drawPrimitivesJson = drawJson,
            busNodesCount = obj.int("busNodesCount"),
            error = obj.str("error")
        )
    }

    private fun encodePrimitiveListJson(list: List<*>): String {
        val items = list.mapNotNull { entry ->
            @Suppress("UNCHECKED_CAST")
            val m = entry as? Map<String, Any?> ?: return@mapNotNull null
            val kind = m.str("kind", "text").replace("\"", "")
            val color = m.str("color", "#00E5FF").replace("\"", "")
            val label = m.str("label").replace("\\", "\\\\").replace("\"", "\\\"")
            val x = (m["x"] as? Number)?.toFloat() ?: 0f
            val y = (m["y"] as? Number)?.toFloat() ?: 0f
            val x2 = (m["x2"] as? Number)?.toFloat() ?: 0f
            val y2 = (m["y2"] as? Number)?.toFloat() ?: 0f
            val r = (m["radius"] as? Number)?.toFloat() ?: 0f
            """{"kind":"$kind","x":$x,"y":$y,"x2":$x2,"y2":$y2,"radius":$r,"color":"$color","label":"$label"}"""
        }
        return "[${items.joinToString(",")}]"
    }

    private fun quoteJsString(value: String): String {
        val sb = StringBuilder(value.length + 16)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }
}
