package dev.splicer.josjis

import dev.splicer.josjis.domain.AppScriptBindingStore
import dev.splicer.josjis.domain.FrameworkKind
import dev.splicer.josjis.domain.GadgetMode
import dev.splicer.josjis.domain.HookScriptAnalyzer
import dev.splicer.josjis.domain.JvmJsQuickEvaluator
import dev.splicer.josjis.domain.SavedScriptItem
import dev.splicer.josjis.domain.StarterDiagnosticScripts
import dev.splicer.josjis.domain.UnifiedScriptCompiler
import dev.splicer.josjis.domain.buildGadgetConfigJson
import dev.splicer.josjis.nativebridge.NativeCoreGateway
import dev.splicer.josjis.nativebridge.JniNativeCoreGateway
import dev.splicer.josjis.system.FrameworkDownloadClient
import dev.splicer.josjis.system.RuntimeArchiveUnpacker
import dev.splicer.josjis.ui.components.JsTokKind
import dev.splicer.josjis.ui.components.tokenizeJsForHighlight
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplicerMultiScriptAndFrameworkTest {

    @Test
    fun appScriptBindingStoreSupportsMultiScriptsOrderingAndLifecycle() {
        val dir = Files.createTempDirectory("splicer_bind_test").toFile()
        try {
            val store = AppScriptBindingStore(File(dir, "bindings.json"))
            val s1 = SavedScriptItem("ssl_bypass", "SSL", "id.dana", "console.log('ssl');", 1L)
            val s2 = SavedScriptItem("crypto_tap", "Crypto", "", "console.log('crypto');", 2L)
            val s3 = SavedScriptItem("root_cloak", "Root", "", "console.log('root');", 3L)

            val seeded = store.syncWithScripts(listOf(s1, s2, s3))
            assertEquals(listOf("ssl_bypass"), seeded.directScriptsForPackage("id.dana"))

            store.togglePackageScript("id.dana", "crypto_tap")
            store.toggleGlobalScript("root_cloak")

            val resolved = store.resolveScriptsForPackage("id.dana", listOf(s1, s2, s3))
            assertEquals(listOf("root_cloak", "ssl_bypass", "crypto_tap"), resolved.map { it.id })

            store.movePackageScript("id.dana", "crypto_tap", -1)
            val reordered = store.loadSnapshot().directScriptsForPackage("id.dana")
            assertEquals(listOf("crypto_tap", "ssl_bypass"), reordered)

            store.onScriptRenamed("crypto_tap", "crypto_tap_v2")
            assertEquals(listOf("crypto_tap_v2", "ssl_bypass"), store.loadSnapshot().directScriptsForPackage("id.dana"))

            store.onScriptDeleted("ssl_bypass")
            assertEquals(listOf("crypto_tap_v2"), store.loadSnapshot().directScriptsForPackage("id.dana"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun unifiedScriptCompilerIsolatesMultiScriptsInIifeScopes() {
        val s1 = SavedScriptItem("mod_a", "A", "com.target", "const tag = 'A';\nconsole.log(tag);", 1L)
        val s2 = SavedScriptItem("mod_b", "B", "com.target", "const tag = 'B';\nconsole.log(tag);", 2L)

        val res = UnifiedScriptCompiler.bundleMultiple(
            scripts = listOf(s1, s2),
            jscoreBootstrap = "var __boot = true;"
        )
        assertTrue(res.allowed)
        assertTrue(res.bundledSource.contains("Multi-Script Runtime Bundle (2 scripts)"))
        assertTrue(res.bundledSource.contains("(function(__splicerScriptId) {"))
        assertTrue(res.bundledSource.contains("})(\"mod_a\");"))
        assertTrue(res.bundledSource.contains("})(\"mod_b\");"))
    }

    @Test
    fun runtimeFrameworkModelsMaintainStealthFilenamesAndValidGadgetConfigs() {
        val forbidden = listOf("hook", "frida", "xposed", "cheat", "mod")
        FrameworkKind.entries.forEach { kind ->
            val lower = kind.stealthFileName.lowercase()
            forbidden.forEach { tok ->
                assertFalse("Stealth filename ${kind.stealthFileName} leaks '$tok'", lower.contains(tok))
            }
        }
        val scriptCfg = buildGadgetConfigJson(GadgetMode.SCRIPT_AUTONOMOUS, 27042)
        assertTrue(scriptCfg.contains("\"type\": \"script\""))
        assertTrue(scriptCfg.contains("librt_bridge.script.so"))

        val listenCfg = buildGadgetConfigJson(GadgetMode.LISTEN_SOCKET, 27199)
        assertTrue(listenCfg.contains("\"type\": \"listen\""))
        assertTrue(listenCfg.contains("\"address\": \"127.0.0.1\""))
        assertTrue(listenCfg.contains("\"port\": 27199"))
    }

    @Test
    fun runtimeArchiveUnpackerVerifiesGzipZipAndRawElf64Arm64() {
        val dir = Files.createTempDirectory("splicer_unpack_test").toFile()
        try {
            val dummyElf = ByteArray(128).apply {
                this[0] = 0x7F
                this[1] = 'E'.code.toByte()
                this[2] = 'L'.code.toByte()
                this[3] = 'F'.code.toByte()
                this[4] = 2 // ELF64
                this[5] = 1 // little-endian
                this[18] = 183.toByte() // EM_AARCH64 (arm64-v8a)
                this[19] = 0
            }

            val gw: NativeCoreGateway = JniNativeCoreGateway
            val gzFile = File(dir, "runtime.gz")
            GZIPOutputStream(FileOutputStream(gzFile)).use { it.write(dummyElf) }
            val gzOut = File(dir, "out_gz")
            val gzRes = RuntimeArchiveUnpacker.unpackAndVerifyElf(gzFile, gzOut, gw)
            assertTrue(gzRes.ok)
            assertEquals("ELF64 (arm64-v8a)", gzRes.archLabel)
            assertEquals(128L, gzRes.sizeBytes)

            val zipFile = File(dir, "runtime.zip")
            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                zos.putNextEntry(ZipEntry("bin/rt_engine_alt"))
                zos.write(dummyElf)
                zos.closeEntry()
            }
            val zipOut = File(dir, "out_zip")
            val zipRes = RuntimeArchiveUnpacker.unpackAndVerifyElf(zipFile, zipOut, gw)
            assertTrue(zipRes.ok)
            assertEquals("ELF64 (arm64-v8a)", zipRes.archLabel)

            val corruptFile = File(dir, "bad.bin").apply { writeText("not-an-elf-binary") }
            val badRes = RuntimeArchiveUnpacker.unpackAndVerifyElf(corruptFile, File(dir, "out_bad"), gw)
            assertFalse(badRes.ok)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun starterDiagnosticScriptsPassStaticAuditCleanly() {
        assertEquals(5, StarterDiagnosticScripts.all.size)
        StarterDiagnosticScripts.all.forEach { preset ->
            assertTrue(preset.id.isNotBlank())
            assertTrue(preset.code.isNotBlank())
            val audit = HookScriptAnalyzer.analyze(preset.code)
            assertTrue("Starter ${preset.id} should be clean", audit.isClean)
            assertEquals("Starter ${preset.id} should have 0 findings", 0, audit.findings.size)
            assertEquals("Starter ${preset.id} should score 100", 100, audit.score)
        }
        val hudScript = StarterDiagnosticScripts.all.first { it.id == "diag_hud_overlay_demo" }
        val eval = JvmJsQuickEvaluator.evaluate(hudScript.code)
        assertTrue("HUD demo evaluation failed: ${eval.error}", eval.ok)
        assertTrue(eval.drawPrimitivesJson.contains("\"kind\":\"rect\""))
        assertTrue(eval.drawPrimitivesJson.contains("\"kind\":\"circle\""))
    }

    @Test
    fun frameworkDownloadClientMatchesFloridaAndFridaAssets() {
        val floridaJson = """
            {
              "tag_name": "17.9.1",
              "assets": [
                {"name": "florida-gadget-17.9.1-android-arm64.so.gz", "browser_download_url": "https://example.invalid/gadget.gz"},
                {"name": "florida-gumjs-17.9.1-android-arm64.a.gz", "browser_download_url": "https://example.invalid/gumjs.a.gz"},
                {"name": "florida-inject-17.9.1-android-arm64.gz", "browser_download_url": "https://example.invalid/inject.gz"},
                {"name": "florida-server-17.9.1-android-arm64.gz", "browser_download_url": "https://example.invalid/florida-server-arm64.gz"},
                {"name": "florida-server-17.9.1-android-x86_64.gz", "browser_download_url": "https://example.invalid/florida-server-x86_64.gz"}
              ]
            }
        """.trimIndent()
        val modHit = FrameworkDownloadClient.parseReleaseAssetJson(floridaJson, FrameworkKind.FRIDA_MOD, "arm64")
        assertEquals("17.9.1", modHit.tag)
        assertEquals("https://example.invalid/florida-server-arm64.gz", modHit.url)

        val modX64 = FrameworkDownloadClient.parseReleaseAssetJson(floridaJson, FrameworkKind.FRIDA_MOD, "x86_64")
        assertEquals("https://example.invalid/florida-server-x86_64.gz", modX64.url)

        val gadgetHit = FrameworkDownloadClient.parseReleaseAssetJson(floridaJson, FrameworkKind.FRIDA_GADGET, "arm64")
        assertEquals("https://example.invalid/gadget.gz", gadgetHit.url)

        val armMiss = FrameworkDownloadClient.parseReleaseAssetJson(floridaJson, FrameworkKind.FRIDA_MOD, "arm")
        assertTrue(armMiss.url.isEmpty())
        assertTrue(armMiss.error.contains("arm"))

        val x86Miss = FrameworkDownloadClient.parseReleaseAssetJson(floridaJson, FrameworkKind.FRIDA_MOD, "x86")
        assertTrue(x86Miss.url.isEmpty())
    }

    @Test
    fun runtimeArchiveUnpackerSeparatesPieServerExecutablesFromSharedObjects() {
        val dir = Files.createTempDirectory("splicer_pt_interp_test").toFile()
        try {
            val gw: NativeCoreGateway = JniNativeCoreGateway
            fun makeElf64Dyn(withPtInterp: Boolean): ByteArray = ByteArray(192).apply {
                this[0] = 0x7F; this[1] = 'E'.code.toByte(); this[2] = 'L'.code.toByte(); this[3] = 'F'.code.toByte()
                this[4] = 2 // ELF64
                this[5] = 1 // LE
                this[16] = 3; this[17] = 0 // ET_DYN
                this[18] = 183.toByte(); this[19] = 0 // EM_AARCH64
                this[32] = 64 // e_phoff = 64
                this[54] = 56 // e_phentsize = 56
                this[56] = 1  // e_phnum = 1
                // phdr[0].p_type at offset 64: 3 = PT_INTERP, 1 = PT_LOAD
                this[64] = if (withPtInterp) 3 else 1
            }

            val pieServerFile = File(dir, "server.elf").apply { writeBytes(makeElf64Dyn(withPtInterp = true)) }
            val soLibFile = File(dir, "gadget.so").apply { writeBytes(makeElf64Dyn(withPtInterp = false)) }

            val srvHeader = RuntimeArchiveUnpacker.inspectElfHeader(pieServerFile)
            assertTrue(srvHeader.ok && srvHeader.hasInterpreter && !srvHeader.isSharedLib)

            val soHeader = RuntimeArchiveUnpacker.inspectElfHeader(soLibFile)
            assertTrue(soHeader.ok && !soHeader.hasInterpreter && soHeader.isSharedLib)

            assertFalse(RuntimeArchiveUnpacker.unpackAndVerifyElf(soLibFile, File(dir, "srv_out"), gw, expectSharedLib = false).ok)
            assertTrue(RuntimeArchiveUnpacker.unpackAndVerifyElf(pieServerFile, File(dir, "srv_ok"), gw, expectSharedLib = false).ok)
            assertFalse(RuntimeArchiveUnpacker.unpackAndVerifyElf(pieServerFile, File(dir, "so_out"), gw, expectSharedLib = true).ok)
            assertTrue(RuntimeArchiveUnpacker.unpackAndVerifyElf(soLibFile, File(dir, "so_ok"), gw, expectSharedLib = true).ok)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun jsSyntaxTokenizerClassifiesCommentsStringsKeywordsAndNumbers() {
        val sample = "const x = 0x10; // note\n/* blk */ console.log(\"hi\", `ok`);"
        val spans = tokenizeJsForHighlight(sample)
        assertTrue(spans.any { it.kind == JsTokKind.KEYWORD && sample.substring(it.start, it.end) == "const" })
        assertTrue(spans.any { it.kind == JsTokKind.NUMBER && sample.substring(it.start, it.end) == "0x10" })
        assertTrue(spans.any { it.kind == JsTokKind.COMMENT && sample.substring(it.start, it.end) == "// note" })
        assertTrue(spans.any { it.kind == JsTokKind.COMMENT && sample.substring(it.start, it.end) == "/* blk */" })
        assertTrue(spans.any { it.kind == JsTokKind.STRING && sample.substring(it.start, it.end) == "\"hi\"" })
        assertTrue(spans.any { it.kind == JsTokKind.STRING && sample.substring(it.start, it.end) == "`ok`" })

        val unterminated = "/* unclosed \"str"
        val safe = tokenizeJsForHighlight(unterminated)
        assertEquals(1, safe.size)
        assertEquals(JsTokKind.COMMENT, safe.first().kind)
    }
}
