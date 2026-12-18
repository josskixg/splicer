package dev.splicer.josjis.domain

import java.io.File
import java.nio.charset.StandardCharsets

data class ScriptBindingSnapshot(
    val globalScripts: List<String> = emptyList(),
    val packageScripts: Map<String, List<String>> = emptyMap()
) {
    fun directScriptsForPackage(packageName: String): List<String> =
        packageScripts[packageName].orEmpty()

    fun effectiveScriptIds(packageName: String): List<String> =
        (globalScripts + directScriptsForPackage(packageName)).distinct()

    fun effectiveCountForPackage(packageName: String): Int =
        effectiveScriptIds(packageName).size

    fun boundPackagesForScript(scriptId: String): Set<String> =
        packageScripts.filterValues { scriptId in it }.keys
}

/**
 * Persists N:M relationships between installed APK package names and multiple `.js` hook scripts
 * plus global scripts, keeping ordered execution chains per target package.
 */
class AppScriptBindingStore(private val storeFile: File) {

    @Synchronized
    fun loadSnapshot(): ScriptBindingSnapshot {
        if (!storeFile.exists()) return ScriptBindingSnapshot()
        val raw = runCatching { storeFile.readText(StandardCharsets.UTF_8) }.getOrDefault("")
        if (raw.isBlank()) return ScriptBindingSnapshot()
        val root = MiniJson.parseObject(raw)
        val globals = (root["global"] as? List<*>)
            ?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            ?.distinct()
            .orEmpty()
        val pkgRaw = root["packages"] as? Map<*, *>
        val pkgMap = linkedMapOf<String, List<String>>()
        pkgRaw?.forEach { (k, v) ->
            val pkg = (k as? String)?.trim().orEmpty()
            val ids = (v as? List<*>)
                ?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
                ?.distinct()
                .orEmpty()
            if (pkg.isNotEmpty() && ids.isNotEmpty()) pkgMap[pkg] = ids
        }
        return ScriptBindingSnapshot(globalScripts = globals, packageScripts = pkgMap)
    }

    @Synchronized
    fun togglePackageScript(packageName: String, scriptId: String): ScriptBindingSnapshot {
        val pkg = packageName.trim()
        val sid = scriptId.trim()
        if (pkg.isEmpty() || sid.isEmpty()) return loadSnapshot()
        val cur = loadSnapshot()
        val map = cur.packageScripts.toMutableMap()
        val list = map[pkg].orEmpty().toMutableList()
        if (sid in list) list.remove(sid) else list.add(sid)
        if (list.isEmpty()) map.remove(pkg) else map[pkg] = list
        return saveSnapshot(cur.copy(packageScripts = map))
    }

    @Synchronized
    fun setPackageScripts(packageName: String, scriptIds: List<String>): ScriptBindingSnapshot {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return loadSnapshot()
        val cur = loadSnapshot()
        val map = cur.packageScripts.toMutableMap()
        val cleaned = scriptIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) map.remove(pkg) else map[pkg] = cleaned
        return saveSnapshot(cur.copy(packageScripts = map))
    }

    @Synchronized
    fun movePackageScript(packageName: String, scriptId: String, delta: Int): ScriptBindingSnapshot {
        val pkg = packageName.trim()
        val cur = loadSnapshot()
        val list = cur.packageScripts[pkg]?.toMutableList() ?: return cur
        val idx = list.indexOf(scriptId)
        val next = idx + delta
        if (idx < 0 || next !in list.indices) return cur
        list.removeAt(idx)
        list.add(next, scriptId)
        val map = cur.packageScripts.toMutableMap()
        map[pkg] = list
        return saveSnapshot(cur.copy(packageScripts = map))
    }

    @Synchronized
    fun toggleGlobalScript(scriptId: String): ScriptBindingSnapshot {
        val sid = scriptId.trim()
        if (sid.isEmpty()) return loadSnapshot()
        val cur = loadSnapshot()
        val globals = cur.globalScripts.toMutableList()
        if (sid in globals) globals.remove(sid) else globals.add(sid)
        return saveSnapshot(cur.copy(globalScripts = globals))
    }

    @Synchronized
    fun onScriptRenamed(oldId: String, newId: String): ScriptBindingSnapshot {
        val oldTrim = oldId.trim()
        val newTrim = newId.trim()
        if (oldTrim.isEmpty() || newTrim.isEmpty() || oldTrim == newTrim) return loadSnapshot()
        val cur = loadSnapshot()
        val globals = cur.globalScripts.map { if (it == oldTrim) newTrim else it }.distinct()
        val map = linkedMapOf<String, List<String>>()
        cur.packageScripts.forEach { (pkg, ids) ->
            map[pkg] = ids.map { if (it == oldTrim) newTrim else it }.distinct()
        }
        return saveSnapshot(ScriptBindingSnapshot(globals, map))
    }

    @Synchronized
    fun onScriptDeleted(deletedId: String): ScriptBindingSnapshot {
        val sid = deletedId.trim()
        val cur = loadSnapshot()
        val globals = cur.globalScripts.filter { it != sid }
        val map = linkedMapOf<String, List<String>>()
        cur.packageScripts.forEach { (pkg, ids) ->
            val next = ids.filter { it != sid }
            if (next.isNotEmpty()) map[pkg] = next
        }
        return saveSnapshot(ScriptBindingSnapshot(globals, map))
    }

    @Synchronized
    fun syncWithScripts(scripts: List<SavedScriptItem>): ScriptBindingSnapshot {
        val cur = loadSnapshot()
        val validIds = scripts.map { it.id }.toSet()
        val globals = cur.globalScripts.filter { it in validIds }.distinct()
        val map = linkedMapOf<String, List<String>>()
        cur.packageScripts.forEach { (pkg, ids) ->
            val kept = ids.filter { it in validIds }.distinct()
            if (kept.isNotEmpty()) map[pkg] = kept
        }
        // Seed legacy single // @target <pkg> headers only when that script is not bound anywhere yet
        scripts.forEach { item ->
            val pkg = item.targetPackage.trim()
            if (pkg.isNotEmpty() && pkg != "global") {
                val alreadyBound = item.id in globals || map.values.any { item.id in it }
                if (!alreadyBound) {
                    map[pkg] = (map[pkg].orEmpty() + item.id).distinct()
                }
            }
        }
        val next = ScriptBindingSnapshot(globals, map)
        return if (next != cur) saveSnapshot(next) else cur
    }

    fun resolveScriptsForPackage(
        packageName: String,
        allScripts: List<SavedScriptItem>,
        includeGlobal: Boolean = true
    ): List<SavedScriptItem> {
        val byId = allScripts.associateBy { it.id }
        val snap = loadSnapshot()
        val ids = if (includeGlobal) snap.effectiveScriptIds(packageName) else snap.directScriptsForPackage(packageName)
        return ids.mapNotNull { byId[it] }
    }

    @Synchronized
    private fun saveSnapshot(snapshot: ScriptBindingSnapshot): ScriptBindingSnapshot {
        storeFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val sb = StringBuilder()
        sb.append("{\n  \"global\": [")
        sb.append(snapshot.globalScripts.joinToString(", ") { "\"${escapeJson(it)}\"" })
        sb.append("],\n  \"packages\": {")
        if (snapshot.packageScripts.isNotEmpty()) {
            sb.append("\n")
            val entries = snapshot.packageScripts.entries.toList()
            entries.forEachIndexed { idx, (pkg, ids) ->
                sb.append("    \"").append(escapeJson(pkg)).append("\": [")
                sb.append(ids.joinToString(", ") { "\"${escapeJson(it)}\"" })
                sb.append("]")
                if (idx < entries.lastIndex) sb.append(",")
                sb.append("\n")
            }
            sb.append("  ")
        }
        sb.append("}\n}\n")
        runCatching { storeFile.writeText(sb.toString(), StandardCharsets.UTF_8) }
        return snapshot
    }

    private fun escapeJson(raw: String): String =
        raw.replace("\\", "\\\\").replace("\"", "\\\"")
}
