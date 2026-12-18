package dev.splicer.josjis

import dev.splicer.josjis.domain.ApkForensicsReport
import dev.splicer.josjis.domain.ApkNativeLibEntry
import dev.splicer.josjis.domain.EngineHookTemplateGenerator
import dev.splicer.josjis.domain.FindingSeverity
import dev.splicer.josjis.domain.FrameworkKind
import dev.splicer.josjis.domain.HookScriptAnalyzer
import dev.splicer.josjis.system.FrameworkDownloadClient
import dev.splicer.josjis.system.OnDeviceInjector
import dev.splicer.josjis.system.RemoteUrlResolver
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplicerUrlAndTemplateTest {

    @Test
    fun remoteUrlResolverNormalizesBlobGistAndReleaseUrls() {
        assertEquals(
            "https://raw.githubusercontent.com/owner/repo/main/hooks/trace.js",
            RemoteUrlResolver.normalizeDirectUrl("  'https://github.com/owner/repo/blob/main/hooks/trace.js' ")
        )
        assertEquals(
            "https://gist.github.com/devuser/0123456789abcdef/raw",
            RemoteUrlResolver.normalizeDirectUrl("https://gist.github.com/devuser/0123456789abcdef")
        )
        assertEquals(
            "https://api.github.com/repos/fork/Florida/releases/latest",
            RemoteUrlResolver.parseGitHubReleaseApiFromUrl("https://github.com/fork/Florida")
        )
        assertEquals(
            "https://api.github.com/repos/frida/frida/releases/tags/16.7.19",
            RemoteUrlResolver.parseGitHubReleaseApiFromUrl("https://github.com/frida/frida/releases/tag/16.7.19")
        )
        assertNull(
            RemoteUrlResolver.parseGitHubReleaseApiFromUrl("https://github.com/frida/frida/releases/download/16.7.19/frida-inject-16.7.19-android-x86_64.xz")
        )
        assertEquals(
            "16.7.19",
            RemoteUrlResolver.deriveVersionLabelFromUrl("https://github.com/frida/frida/releases/download/16.7.19/frida-inject-16.7.19-android-x86_64.xz")
        )
    }

    @Test
    fun remoteUrlResolverDetectsHtmlPayloads() {
        assertTrue(RemoteUrlResolver.looksLikeHtmlPayload("text/html; charset=utf-8", ByteArray(0), 0))
        val doc = "  <!DOCTYPE html><html>".toByteArray(StandardCharsets.UTF_8)
        assertTrue(RemoteUrlResolver.looksLikeHtmlPayload("application/octet-stream", doc, doc.size))
        val js = "console.log('ok');".toByteArray(StandardCharsets.UTF_8)
        assertFalse(RemoteUrlResolver.looksLikeHtmlPayload("application/javascript", js, js.size))
    }

    @Test
    fun frameworkDownloadClientMatchesFridaInjectAndRejectsTarDevkits() {
        val fridaJson = """
            {
              "tag_name": "17.32.1",
              "assets": [
                {"name": "frida-core-devkit-17.32.1-android-x86_64.tar.xz", "browser_download_url": "https://example.invalid/devkit.tar.xz"},
                {"name": "frida-server-17.32.1-android-x86_64.xz", "browser_download_url": "https://example.invalid/server.xz"},
                {"name": "frida-inject-17.32.1-android-x86_64.xz", "browser_download_url": "https://example.invalid/inject-x64.xz"},
                {"name": "frida-inject-17.32.1-android-x86.xz", "browser_download_url": "https://example.invalid/inject-x86.xz"}
              ]
            }
        """.trimIndent()
        val injectHit = FrameworkDownloadClient.parseReleaseAssetJson(fridaJson, FrameworkKind.FRIDA_INJECT, "x86_64")
        assertEquals("17.32.1", injectHit.tag)
        assertEquals("https://example.invalid/inject-x64.xz", injectHit.url)
    }

    @Test
    fun engineHookTemplateGeneratorProducesCleanAuditTemplates() {
        val il2cppReport = ApkForensicsReport(
            packageName = "com.example.game",
            versionName = "1.0",
            minSdk = 26,
            targetSdk = 35,
            apkSizeBytes = 1024L,
            dexCount = 2,
            detectedEngine = "Unity IL2CPP",
            il2cppMetadataStatus = "Standard (0xFAB11BAF)",
            certSha256 = "AA",
            abis = listOf("arm64-v8a"),
            nativeLibs = listOf(ApkNativeLibEntry("arm64-v8a", "libil2cpp.so", "lib/arm64-v8a/libil2cpp.so", 100L, 50L, true)),
            exportedComponents = emptyList()
        )
        val (il2Name, il2Code) = EngineHookTemplateGenerator.generateForReport(il2cppReport)
        assertEquals("il2cpp_game", il2Name)
        assertTrue(il2Code.contains("libil2cpp.so"))
        assertTrue(il2Code.contains("if (base && RVA_TARGET > 0"))
        assertTrue(HookScriptAnalyzer.analyze(il2Code).isClean)

        val nativeReport = il2cppReport.copy(
            packageName = "dev.splicer.josjis",
            detectedEngine = "Native C/C++ (NDK)",
            il2cppMetadataStatus = "N/A",
            nativeLibs = listOf(
                ApkNativeLibEntry("x86_64", "libandroidx.graphics.path.so", "lib/x86_64/libandroidx.graphics.path.so", 16_000L, 8_000L, true),
                ApkNativeLibEntry("x86_64", "libsplicer.so", "lib/x86_64/libsplicer.so", 420_000L, 180_000L, true)
            )
        )
        val (natName, natCode) = EngineHookTemplateGenerator.generateForReport(nativeReport)
        assertEquals("native_josjis", natName)
        assertTrue(natCode.contains("libsplicer.so"))
        assertFalse(natCode.contains("libandroidx.graphics.path.so"))
        assertEquals(100, HookScriptAnalyzer.analyze(natCode).score)

        val shooterLibs = listOf(
            ApkNativeLibEntry("arm64-v8a", "libandroidx.graphics.path.so", "lib/arm64-v8a/libandroidx.graphics.path.so", 16_000L, 8_000L, true),
            ApkNativeLibEntry("arm64-v8a", "libc++_shared.so", "lib/arm64-v8a/libc++_shared.so", 950_000L, 400_000L, true),
            ApkNativeLibEntry("arm64-v8a", "libengine_core.so", "lib/arm64-v8a/libengine_core.so", 4_500_000L, 1_800_000L, true)
        )
        assertEquals("libengine_core.so", EngineHookTemplateGenerator.pickPrimaryAppSo("com.studio.shooter", shooterLibs))

        val managedReport = il2cppReport.copy(
            packageName = "com.example.notes",
            detectedEngine = "Kotlin / Java Managed",
            il2cppMetadataStatus = "N/A",
            nativeLibs = emptyList()
        )
        val (manName, manCode) = EngineHookTemplateGenerator.generateForReport(managedReport)
        assertEquals("hook_notes", manName)
        assertTrue(manCode.contains("Java.perform"))
        assertTrue(HookScriptAnalyzer.analyze(manCode).isClean)
    }

    @Test
    fun onDeviceInjectorBuildsExactFridaInjectAndSelinuxStageCommands() {
        val cmd = OnDeviceInjector.buildAdbInjectCommand(
            localBinPath = "/data/user/0/dev.splicer.josjis/files/ws_rt/rt_inject_cli",
            localBundlePath = "/data/user/0/dev.splicer.josjis/files/ws_scopes/com.app_bundle.js",
            packageName = "com.app"
        )
        assertTrue(cmd.contains("restorecon /data/local/tmp/rt_inject_cli /data/local/tmp/ws_com.app_bundle.js"))
        assertTrue(cmd.contains("pidof com.app"))
        assertTrue(cmd.contains("-s /data/local/tmp/ws_com.app_bundle.js"))

        val stage = OnDeviceInjector.buildSelinuxStageCommands(
            localBinPath = "/tmp/rt_inject_cli",
            remoteBin = "/data/local/tmp/rt_inject_cli",
            localBundlePath = "/tmp/bundle.js",
            remoteJs = "/data/local/tmp/bundle.js"
        )
        assertTrue(stage.contains("chcon u:object_r:system_file:s0"))
        assertTrue(stage.contains("chcon u:object_r:shell_data_file:s0"))
        assertTrue(stage.contains("chown 0:2000"))
    }

    @Test
    fun remoteUrlResolverHandlesGistVariantsAndEsmAuditRule() {
        val anonGist = "https://gist.github.com/0123456789abcdef/"
        val resolvedAnon = RemoteUrlResolver.normalizeDirectUrl(anonGist)
        assertEquals("https://gist.github.com/0123456789abcdef/raw", resolvedAnon)
        assertEquals("gist_01234567.js", RemoteUrlResolver.deriveScriptNameFromUrl(anonGist, resolvedAnon))

        val fragGist = "https://gist.github.com/dev/0123456789abcdef#file-ssl_trace-js"
        val resolvedFrag = RemoteUrlResolver.normalizeDirectUrl(fragGist)
        assertEquals("https://gist.github.com/dev/0123456789abcdef/raw", resolvedFrag)
        assertEquals("ssl_trace.js", RemoteUrlResolver.deriveScriptNameFromUrl(fragGist, resolvedFrag))

        val esmSample = "import { hexdump } from './hexdump.js';\nexport class Console {}"
        val report = HookScriptAnalyzer.analyze(esmSample)
        assertEquals(88, report.score)
        assertEquals(1, report.findings.size)
        assertEquals(FindingSeverity.WARNING, report.findings.first().severity)
        assertEquals("ESM_UNBUNDLED_MODULE", report.findings.first().code)
    }
}
