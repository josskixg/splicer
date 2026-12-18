package dev.splicer.josjis

import dev.splicer.josjis.domain.AobScanResult
import dev.splicer.josjis.domain.DaemonStatusInfo
import dev.splicer.josjis.domain.DuplicateHookOverwriteRule
import dev.splicer.josjis.domain.EngineStatus
import dev.splicer.josjis.domain.FindingSeverity
import dev.splicer.josjis.domain.HookAuditRule
import dev.splicer.josjis.domain.HookBusState
import dev.splicer.josjis.domain.HookPresets
import dev.splicer.josjis.domain.HookScriptAnalyzer
import dev.splicer.josjis.domain.InProcessDexInspector
import dev.splicer.josjis.domain.JvmJsQuickEvaluator
import dev.splicer.josjis.domain.OverlayFrameState
import dev.splicer.josjis.domain.ScriptCatalog
import dev.splicer.josjis.domain.ScriptFinding
import dev.splicer.josjis.domain.ScriptRepository
import dev.splicer.josjis.domain.SelfSpliceResult
import dev.splicer.josjis.domain.SplicerDeepLinkParser
import dev.splicer.josjis.domain.UnifiedScriptCompiler
import dev.splicer.josjis.system.PrivilegeController
import dev.splicer.josjis.system.PrivilegeTier
import dev.splicer.josjis.ui.theme.ThemeMode
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplicerUnitTest {

    @Test
    fun cleanUnifiedPresetsPassAllAuditSpecifications() {
        val cleanPresets = HookPresets.all.filter { it.id != "legacy_buggy_demo" }
        assertTrue(cleanPresets.isNotEmpty())
        for (preset in cleanPresets) {
            val report = HookScriptAnalyzer.analyze(preset.code)
            assertTrue(
                "Preset ${preset.id} should have no CRITICAL findings, got ${report.findings}",
                report.isClean
            )
            assertEquals(100, report.score)
        }
    }

    @Test
    fun legacyBuggyDemoTriggersRuleEngineSpecifications() {
        val buggy = HookPresets.all.first { it.id == "legacy_buggy_demo" }
        val report = HookScriptAnalyzer.analyze(buggy.code)
        assertFalse(report.isClean)

        val codes = report.findings.map { it.code }.toSet()
        assertTrue(codes.contains("DUPLICATE_HOOK_OVERWRITE"))
        assertTrue(codes.contains("DEX_CLASS_LEAK_IN_CALLBACK"))
        assertTrue(codes.contains("STATIC_REGISTER_CLASS_NAME"))
        assertTrue(codes.contains("DLOPEN_NULL_MAIN_HANDLE"))
        assertTrue(codes.contains("RAW_NEGATIVE_RETVAL_REPLACE"))
        assertTrue(report.findings.any { it.severity == FindingSeverity.CRITICAL })
    }

    @Test
    fun customSpecificationRuleComposesIntoRuleEngine() {
        val forbidEvalRule = HookAuditRule { ctx ->
            ctx.lines.filter { it.code.contains("eval(") }.map { line ->
                ScriptFinding(
                    severity = FindingSeverity.CRITICAL,
                    code = "FORBIDDEN_EVAL",
                    line = line.number,
                    summary = "Dynamic eval() prohibited.",
                    recommendation = "Inline verified hook module."
                )
            }
        }
        val report = HookScriptAnalyzer.analyze(
            script = """eval("malicious()");""",
            rules = listOf(DuplicateHookOverwriteRule, forbidEvalRule)
        )
        assertFalse(report.isClean)
        assertEquals(listOf("FORBIDDEN_EVAL"), report.findings.map { it.code })
    }

    @Test
    fun wildcardBindIsFlaggedAsCritical() {
        val report = HookScriptAnalyzer.analyze("""const host = "0.0.0.0:27042";""")
        assertFalse(report.isClean)
        assertTrue(report.findings.any { it.code == "UNSAFE_WILDCARD_BIND" })
    }

    @Test
    fun miniJsonParsesNativeEnginePayloadsCleanly() {
        val statusJson = """
            {"pid":4321,"uid":10234,"pageSize":16384,"abi":"arm64-v8a","suFound":false,"suPath":"","kernelNodeFound":false,"mappedModules":84,"elfModules":51,"activeSplices":0,"ledgerEntries":2}
        """.trimIndent()
        val st = EngineStatus.fromJson(statusJson)
        assertEquals(4321, st.pid)
        assertEquals(16384, st.pageSize)
        assertEquals("arm64-v8a", st.abi)
        assertEquals(51, st.elfModules)

        val spliceJson = """
            {"ok":true,"arch":"arm64-v8a","ledgerId":1,"pageAddress":"0x7100400000","pageSize":4096,"baselineValue":42,"splicedValue":99,"restoredValue":42,"aobMatchOffset":0,"elapsedUs":18,"beforeHex":"40 05 80 52 C0 03 5F D6","cutHex":"60 0C 80 52 C0 03 5F D6","afterHex":"40 05 80 52 C0 03 5F D6","detail":"verified"}
        """.trimIndent()
        val sp = SelfSpliceResult.fromJson(spliceJson)
        assertTrue(sp.ok)
        assertEquals(42, sp.baselineValue)
        assertEquals(99, sp.splicedValue)
        assertEquals(42, sp.restoredValue)
        assertEquals(sp.beforeHex, sp.afterHex)

        val aobJson = """
            {"ok":true,"pattern":"FD 7B ?? A9","arenaBytes":4096,"elapsedUs":7,"hitCount":2,"offsets":["0x180","0x9c0"]}
        """.trimIndent()
        val aob = AobScanResult.fromJson(aobJson)
        assertTrue(aob.ok)
        assertEquals(2, aob.hitCount)
        assertEquals(listOf("0x180", "0x9c0"), aob.offsets)
    }

    @Test
    fun scriptRepositoryPersistsAndDeletesScripts() {
        val dir = Files.createTempDirectory("splicer_scripts_test").toFile()
        try {
            val repo = ScriptRepository(dir)
            val saved = repo.saveScript("My Audit Script", "com.example.app", "console.log('ok');")
            assertEquals("my_audit_script", saved.id)
            val listed = repo.listScripts()
            assertEquals(1, listed.size)
            assertEquals("com.example.app", listed.first().targetPackage)
            assertEquals("console.log('ok');", listed.first().code)
            assertTrue(repo.deleteScript(saved.id))
            assertTrue(repo.listScripts().isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun unifiedScriptCompilerEnforcesAuditGate() {
        val blocked = UnifiedScriptCompiler.bundle(
            userCode = """const host = "0.0.0.0:27042";""",
            jscoreBootstrap = "// jscore"
        )
        assertFalse(blocked.allowed)

        val clean = UnifiedScriptCompiler.bundle(
            userCode = "Splicer.bus.attach('File.exists', 'audit', {}, 10);",
            jscoreBootstrap = "// jscore",
            il2cppBridge = "// il2cpp",
            r2Agent = "// r2"
        )
        assertTrue(clean.allowed)
        assertTrue(clean.bundledSource.contains("// jscore"))
        assertTrue(clean.bundledSource.contains("// il2cpp"))
        assertTrue(clean.bundledSource.contains("// r2"))
    }

    @Test
    fun deepLinkParserAndExtendedModelsWorkCleanly() {
        val parsed = SplicerDeepLinkParser.parse(
            "splicer://script?name=demo&target=com.example.game&code=console.log(1)"
        )
        assertNotNull(parsed)
        assertEquals("script", parsed!!.host)
        assertEquals("demo", parsed.name)
        assertEquals("com.example.game", parsed.targetPackage)
        assertEquals("console.log(1)", parsed.code)

        val bus = HookBusState.fromJson(
            """{"activeCount":1,"nodes":[{"id":1,"target":"File.exists","module":"audit","priority":10,"enabled":true,"state":"ATTACHED"}]}"""
        )
        assertEquals(1, bus.activeCount)
        assertEquals("audit", bus.nodes.first().module)

        val daemon = DaemonStatusInfo.fromJson(
            """{"ok":true,"pid":777,"uid":0,"watcherBackend":"cn_proc","watched":["com.example.app"]}"""
        )
        assertTrue(daemon.running)
        assertEquals("cn_proc", daemon.watcherBackend)
        assertEquals(listOf("com.example.app"), daemon.watchedPackages)

        val hud = OverlayFrameState.fromJson(
            """{"frameSeq":3,"primitives":[{"kind":"rect","x":10,"y":20,"x2":100,"y2":80,"radius":0,"color":"#00E5FF","label":"HUD"}]}"""
        )
        assertEquals(3L, hud.frameSeq)
        assertEquals(1, hud.primitives.size)
        assertEquals("rect", hud.primitives.first().kind)
    }

    @Test
    fun jvmJsQuickEvaluatorGatesCriticalFindingsAndParsesPrimitives() {
        val blocked = JvmJsQuickEvaluator.evaluate("""const host = "0.0.0.0:27042";""")
        assertFalse(blocked.ok)
        assertTrue(blocked.error.contains("UNSAFE_WILDCARD_BIND"))

        val cleanCode = """
            Splicer.bus.attach("java.security.MessageDigest.digest", "tap", { onEnter(ctx) {} }, 10);
            r2.translateToMcp("iM");
            moddraw.rect(10, 20, 120, 60, "#00E5FF");
        """.trimIndent()
        val okRes = JvmJsQuickEvaluator.evaluate(cleanCode)
        assertTrue(okRes.ok)
        assertEquals(1, okRes.busNodesCount)
        assertTrue(okRes.logs.any { it.contains("r2.translateToMcp(iM)") })
        val frame = OverlayFrameState.fromJson("""{"frameSeq":1,"primitives":${okRes.drawPrimitivesJson}}""")
        assertEquals(1, frame.primitives.size)
        assertEquals("rect", frame.primitives.first().kind)
    }

    @Test
    fun inProcessDexInspectorFindsMethodsAndGeneratesCleanSnippets() {
        val hits = InProcessDexInspector.searchMethods("MessageDigest")
        assertTrue(hits.isNotEmpty())
        assertTrue(hits.any { it.methodName == "getInstance" || it.methodName == "digest" })
        val snippet = hits.first().busAttachSnippet
        val audit = HookScriptAnalyzer.analyze(snippet)
        assertTrue(audit.isClean)
        assertEquals(100, audit.score)
    }

    @Test
    fun scriptCatalogParsesAndImportsCleanScripts() {
        val catalogJson = """
            [
              {"id":"hud_box","name":"HUD Box","targetPackage":"dev.splicer.josjis","description":"HUD","code":"moddraw.rect(1,2,30,40);"},
              {"id":"bad_bind","name":"Bad","targetPackage":"dev.splicer.josjis","description":"Bad","code":"const a = '0.0.0.0:1234';"}
            ]
        """.trimIndent()
        val dir = Files.createTempDirectory("splicer_catalog_test").toFile()
        try {
            val repo = ScriptRepository(dir)
            val imported = ScriptCatalog.importAllToRepository(catalogJson, repo)
            assertEquals(1, imported.size)
            assertEquals("hud_box", imported.first().id)
            assertEquals(1, repo.listScripts().size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun themeModeCyclesDeterministically() {
        assertEquals(ThemeMode.DARK, ThemeMode.SYSTEM.next())
        assertEquals(ThemeMode.LIGHT, ThemeMode.DARK.next())
        assertEquals(ThemeMode.SYSTEM, ThemeMode.LIGHT.next())
    }

    @Test
    fun runtimeAssetsBundleAllJsHookAndFridaApis() {
        val base = listOf(
            File("src/main/assets/runtime"),
            File("app/src/main/assets/runtime")
        ).first { it.exists() }
        val read = { name: String -> File(base, name).readText() }
        val preset = HookPresets.all.first { it.id == "unified_ssl" }
        val res = UnifiedScriptCompiler.bundle(
            userCode = preset.code,
            jscoreBootstrap = read("rt_core.js"),
            fridaCompat = read("rt_compat.js"),
            jscoreGlobals = read("rt_env.js"),
            il2cppBridge = read("rt_meta.js"),
            r2Agent = read("rt_cli.js")
        )
        assertTrue(res.allowed)
        listOf(
            "Java", "Interceptor", "Module", "Process", "Memory",
            "crypto", "base64", "dex", "modmenu", "moddraw", "SplicerSsl"
        ).forEach { token ->
            assertTrue("Bundled output missing $token", res.bundledSource.contains(token))
        }
    }

    @Test
    fun privilegeControllerResolvesTiersAndDaemonPathsCleanly() {
        assertEquals(
            PrivilegeTier.ROOT_SU,
            PrivilegeController.resolveActiveTier(
                suAvailable = true,
                shizukuInstalled = true,
                shizukuBinderAlive = true,
                shizukuPermissionGranted = true
            )
        )
        assertEquals(
            PrivilegeTier.SHIZUKU_SHELL,
            PrivilegeController.resolveActiveTier(
                suAvailable = false,
                shizukuInstalled = true,
                shizukuBinderAlive = false,
                shizukuPermissionGranted = true
            )
        )
        assertEquals(
            PrivilegeTier.APP_SANDBOX,
            PrivilegeController.resolveActiveTier(
                suAvailable = false,
                shizukuInstalled = false,
                shizukuBinderAlive = false,
                shizukuPermissionGranted = false
            )
        )

        val rootCmd = PrivilegeController.buildDaemonCommand(
            appNativeLibDir = "/data/app/dev.splicer.josjis/lib/arm64",
            appUid = 10234,
            watchPackage = "com.example.game",
            tier = PrivilegeTier.ROOT_SU,
            targetDebuggable = false
        )
        assertTrue(rootCmd.startsWith("su -c"))
        assertTrue(rootCmd.contains("/data/app/dev.splicer.josjis/lib/arm64/libsplicerd.so"))

        val shizukuDbgCmd = PrivilegeController.buildDaemonCommand(
            appNativeLibDir = "/data/app/dev.splicer.josjis/lib/arm64",
            appUid = 10234,
            watchPackage = "com.example.dbg",
            tier = PrivilegeTier.SHIZUKU_SHELL,
            targetDebuggable = true
        )
        assertTrue(shizukuDbgCmd.startsWith("rish -c"))
        assertTrue(shizukuDbgCmd.contains("Debuggable target"))

        val shizukuRelCmd = PrivilegeController.buildDaemonCommand(
            appNativeLibDir = "/data/app/dev.splicer.josjis/lib/arm64",
            appUid = 10234,
            watchPackage = "com.example.rel",
            tier = PrivilegeTier.SHIZUKU_SHELL,
            targetDebuggable = false
        )
        assertTrue(shizukuRelCmd.contains("Release target"))
    }
}
