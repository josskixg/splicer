package dev.splicer.josjis

import dev.splicer.josjis.domain.LogCategory
import dev.splicer.josjis.domain.ScriptRepository
import dev.splicer.josjis.domain.ScriptStorageIo
import dev.splicer.josjis.domain.SplicerLogHub
import dev.splicer.josjis.system.PrivilegeController
import dev.splicer.josjis.system.PrivilegeStatus
import dev.splicer.josjis.system.PrivilegeTier
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplicerScriptImportTest {

    @Test
    fun validateAndNormalizeJsPayloadHandlesBomCrLfAndTargetHeader() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val rawText = "// @target id.dana\r\nconsole.log('ready');\r\nSplicer.bus.attach('a.b', 'x', 10);\r\n"
        val bytes = bom + rawText.toByteArray(StandardCharsets.UTF_8)

        val res = ScriptStorageIo.validateAndNormalizeJsPayload(
            displayName = "dana_capture.js",
            rawBytes = bytes,
            defaultTarget = "com.fallback"
        )
        assertTrue(res.isSuccess)
        val payload = res.getOrThrow()
        assertEquals("dana_capture", payload.suggestedName)
        assertEquals("id.dana", payload.targetPackage)
        assertFalse(payload.code.contains("\r"))
        assertTrue(payload.code.startsWith("console.log('ready');"))
    }

    @Test
    fun validateAndNormalizeJsPayloadRejectsEmptyBinaryAndOversized() {
        val emptyRes = ScriptStorageIo.validateAndNormalizeJsPayload("empty.js", ByteArray(0))
        assertTrue(emptyRes.isFailure)

        val elfBytes = byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 0x00)
        val binRes = ScriptStorageIo.validateAndNormalizeJsPayload("libtest.so", elfBytes)
        assertTrue(binRes.isFailure)

        val hugeBytes = ByteArray(ScriptStorageIo.MAX_SCRIPT_BYTES + 1) { 'a'.code.toByte() }
        val hugeRes = ScriptStorageIo.validateAndNormalizeJsPayload("huge.js", hugeBytes)
        assertTrue(hugeRes.isFailure)
    }

    @Test
    fun scriptRepositoryCreatesBlankAndRenamesWithTargetPreserved() {
        val dir = Files.createTempDirectory("splicer_repo_test").toFile()
        try {
            val repo = ScriptRepository(dir)
            val created = repo.createBlankScript("My Probe!", "id.dana")
            assertEquals("my_probe", created.id)
            assertEquals("id.dana", created.targetPackage)
            assertTrue(created.code.contains("Splicer.bus.attach"))

            val renamed = repo.renameScript("my_probe", "dana_stealth_v2")
            assertNotNull(renamed)
            assertEquals("dana_stealth_v2", renamed!!.id)
            assertEquals("id.dana", renamed.targetPackage)

            val all = repo.listScripts()
            assertEquals(1, all.size)
            assertEquals("dana_stealth_v2", all.first().id)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun splicerLogHubAppendsBoundsAndClearsCleanly() {
        SplicerLogHub.clear()
        SplicerLogHub.log(LogCategory.SCRIPT, "hook attached")
        SplicerLogHub.logLines(LogCategory.ENGINE, listOf("line1", "  ", "line2"))
        val entries = SplicerLogHub.entries.value
        assertEquals(3, entries.size)
        assertEquals(LogCategory.SCRIPT, entries[0].category)
        assertEquals("hook attached", entries[0].message)
        assertEquals(LogCategory.ENGINE, entries[2].category)
        assertEquals("line2", entries[2].message)

        SplicerLogHub.clear()
        assertTrue(SplicerLogHub.entries.value.isEmpty())
    }

    @Test
    fun privilegeControllerResolvesAllFourTiersAndLabels() {
        assertEquals(
            PrivilegeTier.ROOT_SU,
            PrivilegeController.resolveActiveTier(
                suAvailable = true,
                shizukuInstalled = true,
                shizukuBinderAlive = true,
                shizukuPermissionGranted = true,
                shizukuServerUid = 0
            )
        )
        assertEquals(
            PrivilegeTier.SHIZUKU_ROOT,
            PrivilegeController.resolveActiveTier(
                suAvailable = false,
                shizukuInstalled = true,
                shizukuBinderAlive = true,
                shizukuPermissionGranted = true,
                shizukuServerUid = 0
            )
        )
        assertEquals(
            PrivilegeTier.SHIZUKU_SHELL,
            PrivilegeController.resolveActiveTier(
                suAvailable = false,
                shizukuInstalled = true,
                shizukuBinderAlive = true,
                shizukuPermissionGranted = true,
                shizukuServerUid = 2000
            )
        )
        assertEquals(
            PrivilegeTier.SHIZUKU_SHELL,
            PrivilegeController.resolveActiveTier(
                suAvailable = false,
                shizukuInstalled = true,
                shizukuBinderAlive = true,
                shizukuPermissionGranted = false,
                shizukuServerUid = -1
            )
        )
        assertEquals(
            PrivilegeTier.APP_SANDBOX,
            PrivilegeController.resolveActiveTier(
                suAvailable = false,
                shizukuInstalled = true,
                shizukuBinderAlive = false,
                shizukuPermissionGranted = false
            )
        )

        val shizukuRoot = PrivilegeStatus(
            activeTier = PrivilegeTier.SHIZUKU_ROOT,
            shizukuBinderAlive = true,
            shizukuPermissionGranted = true,
            shizukuServerUid = 0
        )
        assertTrue(shizukuRoot.canExecRoot)
        assertTrue(shizukuRoot.canExecShell)
        assertEquals("Shizuku Root", shizukuRoot.execLabel)

        val shizukuShell = shizukuRoot.copy(activeTier = PrivilegeTier.SHIZUKU_SHELL, shizukuServerUid = 2000)
        assertFalse(shizukuShell.canExecRoot)
        assertTrue(shizukuShell.canExecShell)
        assertEquals("Shizuku", shizukuShell.execLabel)
    }
}
