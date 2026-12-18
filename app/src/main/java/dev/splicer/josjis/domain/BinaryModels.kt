package dev.splicer.josjis.domain

data class ElfAnalysisReport(
    val ok: Boolean = false,
    val path: String = "",
    val arch: String = "Unknown",
    val bits: Int = 0,
    val isPie: Boolean = false,
    val entryHex: String = "0x0",
    val fileSize: Long = 0L,
    val soname: String = "",
    val relro: String = "None",
    val nxStack: Boolean = true,
    val hasCanary: Boolean = false,
    val initArrayCount: Int = 0,
    val exportCount: Int = 0,
    val importCount: Int = 0,
    val neededLibs: List<String> = emptyList(),
    val error: String = ""
) {
    companion object {
        fun fromJson(json: String): ElfAnalysisReport {
            val m = MiniJson.parseObject(json)
            val libs = (m["neededLibs"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
            return ElfAnalysisReport(
                ok = m.bool("ok"),
                path = m.str("path"),
                arch = m.str("arch", "Unknown"),
                bits = m.int("bits"),
                isPie = m.bool("isPie"),
                entryHex = m.str("entryHex", "0x0"),
                fileSize = m.long("fileSize"),
                soname = m.str("soname"),
                relro = m.str("relro", "None"),
                nxStack = m.bool("nxStack", true),
                hasCanary = m.bool("hasCanary"),
                initArrayCount = m.int("initArrayCount"),
                exportCount = m.int("exportCount"),
                importCount = m.int("importCount"),
                neededLibs = libs,
                error = m.str("error")
            )
        }
    }
}

data class ElfSymbolHit(
    val name: String,
    val rva: String,
    val size: Long,
    val kind: String,
    val direction: String
) {
    companion object {
        fun listFromJson(json: String): List<ElfSymbolHit> =
            MiniJson.parseArray(json).mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                val m = item as? Map<String, Any?> ?: return@mapNotNull null
                ElfSymbolHit(
                    name = m.str("name"),
                    rva = m.str("rva", "0x0"),
                    size = m.long("size"),
                    kind = m.str("kind", "OTHER"),
                    direction = m.str("direction", "EXPORT")
                )
            }
    }
}

data class ElfStringHit(
    val offset: String,
    val value: String
) {
    companion object {
        fun listFromJson(json: String): List<ElfStringHit> =
            MiniJson.parseArray(json).mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                val m = item as? Map<String, Any?> ?: return@mapNotNull null
                ElfStringHit(offset = m.str("offset", "0x0"), value = m.str("value"))
            }
    }
}

data class ElfAobHit(val fileOffset: String, val rva: String)

data class ElfAobReport(
    val ok: Boolean = false,
    val pattern: String = "",
    val fileBytes: Long = 0L,
    val hitCount: Int = 0,
    val hits: List<ElfAobHit> = emptyList(),
    val error: String = ""
) {
    companion object {
        fun fromJson(json: String): ElfAobReport {
            val m = MiniJson.parseObject(json)
            val rawHits = m["hits"] as? List<*> ?: emptyList<Any?>()
            val parsedHits = rawHits.mapNotNull { row ->
                @Suppress("UNCHECKED_CAST")
                val r = row as? Map<String, Any?> ?: return@mapNotNull null
                ElfAobHit(fileOffset = r.str("fileOffset", "0x0"), rva = r.str("rva", "0x0"))
            }
            return ElfAobReport(
                ok = m.bool("ok"),
                pattern = m.str("pattern"),
                fileBytes = m.long("fileBytes"),
                hitCount = m.int("hitCount"),
                hits = parsedHits,
                error = m.str("error")
            )
        }
    }
}

data class HexValueInspector(
    val u8: Int = 0,
    val u16: Int = 0,
    val i32: Int = 0,
    val u32: Long = 0L,
    val u64Hex: String = "0x0",
    val f32: Double = 0.0,
    val f64: Double = 0.0
)

data class HexDumpReport(
    val ok: Boolean = false,
    val fileSize: Long = 0L,
    val offset: String = "0x0",
    val bytesRead: Int = 0,
    val lines: List<String> = emptyList(),
    val inspector: HexValueInspector = HexValueInspector(),
    val error: String = ""
) {
    companion object {
        fun fromJson(json: String): HexDumpReport {
            val m = MiniJson.parseObject(json)
            val lineList = (m["lines"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
            @Suppress("UNCHECKED_CAST")
            val ins = m["inspector"] as? Map<String, Any?> ?: emptyMap()
            return HexDumpReport(
                ok = m.bool("ok"),
                fileSize = m.long("fileSize"),
                offset = m.str("offset", "0x0"),
                bytesRead = m.int("bytesRead"),
                lines = lineList,
                inspector = HexValueInspector(
                    u8 = ins.int("u8"),
                    u16 = ins.int("u16"),
                    i32 = ins.int("i32"),
                    u32 = ins.long("u32"),
                    u64Hex = ins.str("u64Hex", "0x0"),
                    f32 = (ins["f32"] as? Number)?.toDouble() ?: 0.0,
                    f64 = (ins["f64"] as? Number)?.toDouble() ?: 0.0
                ),
                error = m.str("error")
            )
        }
    }
}

data class ApkNativeLibEntry(
    val abi: String,
    val name: String,
    val zipEntryPath: String,
    val uncompressedSize: Long,
    val compressedSize: Long,
    val pageAligned16k: Boolean
)

data class ExportedComponentInfo(
    val kind: String,
    val name: String,
    val permission: String
)

data class ApkForensicsReport(
    val packageName: String,
    val versionName: String,
    val minSdk: Int,
    val targetSdk: Int,
    val apkSizeBytes: Long,
    val dexCount: Int,
    val detectedEngine: String,
    val il2cppMetadataStatus: String,
    val certSha256: String,
    val abis: List<String>,
    val nativeLibs: List<ApkNativeLibEntry>,
    val exportedComponents: List<ExportedComponentInfo>
)
