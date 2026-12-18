package dev.splicer.josjis.domain

data class CatalogScriptEntry(
    val id: String,
    val name: String,
    val targetPackage: String,
    val description: String,
    val code: String
)

/**
 * Parses offline curated diagnostic script bundles (`assets/runtime/script_catalog.json`)
 * and imports audit-clean entries into the persistent ScriptRepository.
 */
object ScriptCatalog {

    fun parseCatalogJson(json: String): List<CatalogScriptEntry> {
        return MiniJson.parseArray(json).mapNotNull { item ->
            @Suppress("UNCHECKED_CAST")
            val m = item as? Map<String, Any?> ?: return@mapNotNull null
            val id = m.str("id").trim()
            val code = m.str("code")
            if (id.isEmpty() || code.isBlank()) return@mapNotNull null
            CatalogScriptEntry(
                id = id,
                name = m.str("name", id),
                targetPackage = m.str("targetPackage", "dev.splicer.josjis"),
                description = m.str("description"),
                code = code
            )
        }
    }

    fun importAllToRepository(json: String, repo: ScriptRepository): List<SavedScriptItem> {
        val imported = ArrayList<SavedScriptItem>()
        for (entry in parseCatalogJson(json)) {
            val audit = HookScriptAnalyzer.analyze(entry.code)
            if (!audit.isClean) continue
            imported.add(repo.saveScript(entry.id, entry.targetPackage, entry.code))
        }
        return imported
    }
}
