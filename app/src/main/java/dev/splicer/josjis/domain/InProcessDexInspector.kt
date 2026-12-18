package dev.splicer.josjis.domain

import java.lang.reflect.Method

data class MethodSignatureHit(
    val className: String,
    val methodName: String,
    val signature: String,
    val busAttachSnippet: String
)

/**
 * In-process JVM/ART reflection inspector.
 * Scope: inspects only classes loadable by the current process ClassLoader.
 */
object InProcessDexInspector {

    private val defaultCandidateClasses = listOf(
        "java.io.File",
        "java.security.MessageDigest",
        "javax.crypto.Cipher",
        "javax.net.ssl.HttpsURLConnection",
        "java.net.NetworkInterface",
        "dev.splicer.josjis.nativebridge.SplicerNative"
    )

    fun searchMethods(query: String, maxResults: Int = 24): List<MethodSignatureHit> {
        val needle = query.trim()
        val classNames = LinkedHashSet<String>(defaultCandidateClasses)
        if (needle.contains('.')) {
            classNames.add(needle)
        }

        val hits = ArrayList<MethodSignatureHit>()
        val loader = InProcessDexInspector::class.java.classLoader
        for (clsName in classNames) {
            val clazz = runCatching { Class.forName(clsName, false, loader) }.getOrNull() ?: continue
            val methods = runCatching { clazz.declaredMethods }.getOrNull() ?: continue
            for (method in methods) {
                if (method.isSynthetic) continue
                val matches = needle.isEmpty() ||
                    clsName.contains(needle, ignoreCase = true) ||
                    method.name.contains(needle, ignoreCase = true)
                if (!matches) continue
                hits.add(toHit(clsName, method))
                if (hits.size >= maxResults) return hits
            }
        }
        return hits
    }

    private fun toHit(className: String, method: Method): MethodSignatureHit {
        val params = method.parameterTypes.joinToString(", ") { it.simpleName }
        val sig = "${method.returnType.simpleName} ${method.name}($params)"
        val target = "$className.${method.name}"
        val snippet = """Splicer.bus.attach("$target", "tap_${method.name}", { onEnter(ctx) { console.log("hit $target"); } }, 50);"""
        return MethodSignatureHit(
            className = className,
            methodName = method.name,
            signature = sig,
            busAttachSnippet = snippet
        )
    }
}
