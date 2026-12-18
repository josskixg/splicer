package dev.splicer.josjis

import dev.splicer.josjis.domain.ApkForensicsAnalyzer
import dev.splicer.josjis.domain.CodecWorkbench
import dev.splicer.josjis.domain.ElfAnalysisReport
import dev.splicer.josjis.domain.ElfAobReport
import dev.splicer.josjis.domain.ElfSymbolHit
import dev.splicer.josjis.domain.HexDumpReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplicerBinaryAndCodecTest {

    @Test
    fun apkForensicsDetectsEnginesAndMetadataCorrectly() {
        val (il2cppEngine, il2cppStdMeta) = ApkForensicsAnalyzer.detectEngineFromEntries(
            entryNames = setOf(
                "lib/arm64-v8a/libil2cpp.so",
                "assets/bin/Data/Managed/Metadata/global-metadata.dat"
            ),
            metadataMagic = 0xFAB11BAF.toInt(),
            metadataVersion = 29
        )
        assertEquals("Unity IL2CPP", il2cppEngine)
        assertEquals("Standard v29 (0xFAB11BAF)", il2cppStdMeta)

        val (il2cppEncEngine, il2cppEncMeta) = ApkForensicsAnalyzer.detectEngineFromEntries(
            entryNames = setOf("lib/arm64-v8a/libil2cpp.so"),
            metadataMagic = 0x11223344,
            metadataVersion = 0
        )
        assertEquals("Unity IL2CPP", il2cppEncEngine)
        assertTrue(il2cppEncMeta.contains("Protected / Non-Standard Header"))

        val (flutterEngine, _) = ApkForensicsAnalyzer.detectEngineFromEntries(
            setOf("lib/arm64-v8a/libflutter.so", "lib/arm64-v8a/libapp.so")
        )
        assertEquals("Flutter (Dart AOT)", flutterEngine)

        val (unrealEngine, _) = ApkForensicsAnalyzer.detectEngineFromEntries(
            setOf("lib/arm64-v8a/libUE4.so")
        )
        assertEquals("Unreal Engine 4/5", unrealEngine)

        val (rnEngine, _) = ApkForensicsAnalyzer.detectEngineFromEntries(
            setOf("assets/index.android.bundle")
        )
        assertEquals("React Native (Hermes)", rnEngine)

        val (managedEngine, _) = ApkForensicsAnalyzer.detectEngineFromEntries(
            setOf("classes.dex", "AndroidManifest.xml")
        )
        assertEquals("Kotlin / Java Managed", managedEngine)
    }

    @Test
    fun codecWorkbenchComputesExactHashesBase64HexAndXor() {
        val abc = CodecWorkbench.inspectInput("abc", "UTF8", "FF")
        assertEquals("", abc.error)
        assertEquals("61 62 63", abc.hex)
        assertEquals("YWJj", abc.base64)
        assertEquals("352441C2", abc.crc32Hex)
        assertEquals("900150983cd24fb0d6963f7d28e17f72", abc.md5Hex)
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            abc.sha256Hex
        )
        assertEquals("9E 9D 9C", abc.xorPreview)

        val hexMode = CodecWorkbench.inspectInput("2A 00 00 00", "HEX", "00")
        assertEquals("", hexMode.error)
        assertTrue(hexMode.int32LeHex.startsWith("42 (0x2A)"))

        val badHex = CodecWorkbench.inspectInput("XYZ", "HEX", "00")
        assertFalse(badHex.error.isEmpty())
    }

    @Test
    fun binaryModelsParseElfSymbolsAobAndHexPayloads() {
        val elfJson = """
            {"ok":true,"path":"/data/local/tmp/libtest.so","arch":"AArch64","bits":64,"isPie":true,"entryHex":"0x1400","fileSize":131072,"soname":"libtest.so","relro":"Full","nxStack":true,"hasCanary":true,"initArrayCount":3,"exportCount":42,"importCount":18,"neededLibs":["libc.so","liblog.so"]}
        """.trimIndent()
        val elf = ElfAnalysisReport.fromJson(elfJson)
        assertTrue(elf.ok)
        assertEquals("AArch64", elf.arch)
        assertEquals(64, elf.bits)
        assertEquals("Full", elf.relro)
        assertTrue(elf.hasCanary)
        assertEquals(listOf("libc.so", "liblog.so"), elf.neededLibs)

        val symJson = """[{"name":"il2cpp_init","rva":"0x4b210","size":128,"kind":"FUNC","direction":"EXPORT"}]"""
        val syms = ElfSymbolHit.listFromJson(symJson)
        assertEquals(1, syms.size)
        assertEquals("il2cpp_init", syms.first().name)
        assertEquals("0x4b210", syms.first().rva)

        val aobJson = """{"ok":true,"pattern":"FD 7B ?? A9","fileBytes":65536,"hitCount":1,"hits":[{"fileOffset":"0x1200","rva":"0x1200"}]}"""
        val aob = ElfAobReport.fromJson(aobJson)
        assertTrue(aob.ok)
        assertEquals(1, aob.hitCount)

        val hexJson = """{"ok":true,"fileSize":4096,"offset":"0x0","bytesRead":16,"lines":["00000000  7F 45 4C 46  |.ELF|"],"inspector":{"u8":127,"u16":17791,"i32":1179403647,"u32":1179403647,"u64Hex":"0x10102464c457f","f32":0.0,"f64":0.0}}"""
        val hex = HexDumpReport.fromJson(hexJson)
        assertTrue(hex.ok)
        assertEquals(127, hex.inspector.u8)
        assertEquals(1179403647, hex.inspector.i32)
    }
}
