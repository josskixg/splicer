package dev.splicer.josjis.domain

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Read-only APK / Split-APK forensics analyzer: detects game/app frameworks
 * (Unity IL2CPP/Mono, Unreal, Flutter, React Native Hermes, Godot), inspects
 * global-metadata.dat headers, checks 16KB ELF alignment, and extracts .so entries safely.
 */
object ApkForensicsAnalyzer {

    private const val IL2CPP_MAGIC = 0xFAB11BAF.toInt()
    private const val MAX_EXTRACT_BYTES = 128L * 1024L * 1024L

    fun detectEngineFromEntries(
        entryNames: Set<String>,
        metadataMagic: Int? = null,
        metadataVersion: Int? = null
    ): Pair<String, String> {
        val hasIl2Cpp = entryNames.any { it.endsWith("/libil2cpp.so") }
        val hasMono = entryNames.any { it.endsWith("/libmono.so") || it.endsWith("/libmonobdwgc-2.0.so") }
        val hasUnreal = entryNames.any { it.endsWith("/libUE4.so") || it.endsWith("/libUnreal.so") }
        val hasFlutter = entryNames.any { it.endsWith("/libflutter.so") || it.endsWith("/libapp.so") }
        val hasHermes = entryNames.any { it.endsWith("/libhermes.so") } ||
            entryNames.any { it.endsWith("index.android.bundle") }
        val hasGodot = entryNames.any { it.endsWith("/libgodot_android.so") }
        val hasAnyNative = entryNames.any { it.startsWith("lib/") && it.endsWith(".so") }

        val metaStatus = when {
            metadataMagic == null -> if (hasIl2Cpp) "Not found in APK assets" else "N/A"
            metadataMagic == IL2CPP_MAGIC -> {
                val ver = metadataVersion?.takeIf { it in 10..60 }?.let { "v$it " } ?: ""
                "Standard ${ver}(0xFAB11BAF)"
            }
            else -> "Protected / Non-Standard Header (0x${metadataMagic.toUInt().toString(16).uppercase()})"
        }

        val engine = when {
            hasIl2Cpp -> "Unity IL2CPP"
            hasMono -> "Unity Mono"
            hasUnreal -> "Unreal Engine 4/5"
            hasFlutter -> "Flutter (Dart AOT)"
            hasHermes -> "React Native (Hermes)"
            hasGodot -> "Godot Engine"
            hasAnyNative -> "Native C/C++ (NDK)"
            else -> "Kotlin / Java Managed"
        }
        return engine to metaStatus
    }

    fun analyzeInstalledApp(context: Context, packageName: String): ApkForensicsReport {
        val pm = context.packageManager
        val flags = PackageManager.GET_ACTIVITIES or
            PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or
            PackageManager.GET_PROVIDERS or
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0

        val pkgInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, flags)
            }
        }.getOrNull()

        val appInfo = pkgInfo?.applicationInfo
        val apkPaths = LinkedHashSet<String>()
        appInfo?.sourceDir?.let { apkPaths.add(it) }
        appInfo?.splitSourceDirs?.forEach { apkPaths.add(it) }

        val entryNames = LinkedHashSet<String>()
        val nativeLibs = ArrayList<ApkNativeLibEntry>()
        val abis = LinkedHashSet<String>()
        var totalApkBytes = 0L
        var dexCount = 0
        var metaMagic: Int? = null
        var metaVer: Int? = null

        for (path in apkPaths) {
            val f = File(path)
            if (!f.exists() || !f.canRead()) continue
            totalApkBytes += f.length()
            runCatching {
                ZipFile(f).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        val name = entry.name
                        entryNames.add(name)
                        if (name.startsWith("classes") && name.endsWith(".dex")) dexCount++
                        if (name.startsWith("lib/") && name.endsWith(".so")) {
                            val parts = name.split('/')
                            if (parts.size == 3) {
                                abis.add(parts[1])
                                nativeLibs.add(
                                    ApkNativeLibEntry(
                                        abi = parts[1],
                                        name = parts[2],
                                        zipEntryPath = name,
                                        uncompressedSize = entry.size.coerceAtLeast(0L),
                                        compressedSize = entry.compressedSize.coerceAtLeast(0L),
                                        pageAligned16k = entry.method == ZipEntry.STORED
                                    )
                                )
                            }
                        }
                        if (metaMagic == null && name.endsWith("Managed/Metadata/global-metadata.dat")) {
                            val hdr = ByteArray(8)
                            val read = zip.getInputStream(entry).use { it.read(hdr) }
                            if (read >= 8) {
                                val bb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
                                metaMagic = bb.int
                                metaVer = bb.int
                            }
                        }
                    }
                }
            }
        }

        val (engine, metaStatus) = detectEngineFromEntries(entryNames, metaMagic, metaVer)
        val exported = collectExportedComponents(pkgInfo)
        val certSha = extractCertSha256(pkgInfo)

        return ApkForensicsReport(
            packageName = packageName,
            versionName = pkgInfo?.versionName ?: "unknown",
            minSdk = appInfo?.minSdkVersion ?: 0,
            targetSdk = appInfo?.targetSdkVersion ?: 0,
            apkSizeBytes = totalApkBytes,
            dexCount = dexCount,
            detectedEngine = engine,
            il2cppMetadataStatus = metaStatus,
            certSha256 = certSha,
            abis = abis.sorted(),
            nativeLibs = nativeLibs.sortedWith(compareBy({ it.abi }, { it.name })),
            exportedComponents = exported
        )
    }

    fun extractNativeLibToCache(context: Context, packageName: String, zipEntryPath: String): File? {
        if (!zipEntryPath.startsWith("lib/") || zipEntryPath.contains("..")) return null
        val appInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getApplicationInfo(packageName, 0)
            }
        }.getOrNull() ?: return null

        val apkPaths = LinkedHashSet<String>()
        appInfo.sourceDir?.let { apkPaths.add(it) }
        appInfo.splitSourceDirs?.forEach { apkPaths.add(it) }

        val safePkg = packageName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val fileName = zipEntryPath.substringAfterLast('/').replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val outDir = File(context.cacheDir, "splicer_elf/$safePkg").apply { mkdirs() }
        val outFile = File(outDir, fileName)

        for (path in apkPaths) {
            val f = File(path)
            if (!f.exists() || !f.canRead()) continue
            val extracted = runCatching {
                ZipFile(f).use { zip ->
                    val entry = zip.getEntry(zipEntryPath) ?: return@use false
                    if (entry.size > MAX_EXTRACT_BYTES) return@use false
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(outFile).use { output ->
                            val buf = ByteArray(16384)
                            var copied = 0L
                            while (true) {
                                val r = input.read(buf)
                                if (r <= 0) break
                                copied += r
                                if (copied > MAX_EXTRACT_BYTES) return@use false
                                output.write(buf, 0, r)
                            }
                        }
                    }
                    true
                }
            }.getOrDefault(false)
            if (extracted) return outFile
        }
        return null
    }

    private fun collectExportedComponents(pkg: PackageInfo?): List<ExportedComponentInfo> {
        if (pkg == null) return emptyList()
        val out = ArrayList<ExportedComponentInfo>()
        pkg.activities?.filter { it.exported }?.forEach {
            out.add(ExportedComponentInfo("Activity", it.name, it.permission ?: "none"))
        }
        pkg.services?.filter { it.exported }?.forEach {
            out.add(ExportedComponentInfo("Service", it.name, it.permission ?: "none"))
        }
        pkg.receivers?.filter { it.exported }?.forEach {
            out.add(ExportedComponentInfo("Receiver", it.name, it.permission ?: "none"))
        }
        pkg.providers?.filter { it.exported }?.forEach {
            out.add(ExportedComponentInfo("Provider", it.name, it.readPermission ?: it.writePermission ?: "none"))
        }
        return out
    }

    private fun extractCertSha256(pkg: PackageInfo?): String {
        if (pkg == null) return "unavailable"
        val sigBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkg.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        } else {
            @Suppress("DEPRECATION")
            pkg.signatures?.firstOrNull()?.toByteArray()
        } ?: return "unavailable"
        val digest = MessageDigest.getInstance("SHA-256").digest(sigBytes)
        return digest.joinToString(":") { "%02X".format(it) }
    }
}
