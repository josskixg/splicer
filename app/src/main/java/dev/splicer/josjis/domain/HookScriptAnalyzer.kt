package dev.splicer.josjis.domain

enum class FindingSeverity {
    CRITICAL,
    WARNING,
    INFO
}

data class ScriptFinding(
    val severity: FindingSeverity,
    val code: String,
    val line: Int,
    val summary: String,
    val recommendation: String
)

data class ScriptAuditReport(
    val score: Int,
    val hookCount: Int,
    val findings: List<ScriptFinding>
) {
    val isClean: Boolean
        get() = findings.none { it.severity == FindingSeverity.CRITICAL }
}

/**
 * Rule-Engine Runner evaluating all registered HookAuditRule specifications.
 */
object HookScriptAnalyzer {

    val defaultRules: List<HookAuditRule> = listOf(
        DuplicateHookOverwriteRule,
        DexClassLeakInCallbackRule,
        StaticRegisterClassNameRule,
        PosixNativeFootgunRule,
        SecurityAndHotPathRule,
        UnbundledEsModuleRule
    )

    fun analyze(
        script: String,
        rules: List<HookAuditRule> = defaultRules
    ): ScriptAuditReport {
        val ctx = ScriptScanContext(script)
        val findings = rules.flatMap { it.evaluate(ctx) }
            .sortedWith(compareBy({ it.severity.ordinal }, { it.line }))

        val penalty: Int = findings.sumOf { finding ->
            when (finding.severity) {
                FindingSeverity.CRITICAL -> 28
                FindingSeverity.WARNING -> 12
                FindingSeverity.INFO -> 3
            }.toInt()
        }
        return ScriptAuditReport(
            score = (100 - penalty).coerceIn(0, 100),
            hookCount = ctx.totalHooks,
            findings = findings
        )
    }
}
