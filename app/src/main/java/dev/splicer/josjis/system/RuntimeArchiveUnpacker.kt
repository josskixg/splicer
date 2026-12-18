package dev.splicer.josjis.system

import dev.splicer.josjis.nativebridge.NativeCoreGateway
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

object RuntimeArchiveUnpacker {

    private const val MAX_UNPACKED_BYTES = 256L * 1024L * 1024L

    data class UnpackResult(
        val ok: Boolean,
        val archLabel: String = "",
        val sizeBytes: Long = 0L,
        val detail: String = "",
        val isSharedLib: Boolean = false,
        val hasInterpreter: Boolean = false
    )

    fun unpackAndVerifyElf(
        archiveFile: File,
        destBinary: File,
        gateway: NativeCoreGateway,
        expectSharedLib: Boolean? = null
    ): UnpackResult {
        if (!archiveFile.exists() || archiveFile.length() < 6L) {
            return UnpackResult(false, detail = "Downloaded/imported file is empty")
        }
        destBinary.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val tmpOut = File(destBinary.parentFile, "${destBinary.name}.part")
        if (tmpOut.exists()) tmpOut.delete()

        val head = ByteArray(6)
        FileInputStream(archiveFile).use { fis -> fis.read(head) }

        val unpackRes: Pair<Boolean, String> = when {
            isXzMagic(head) -> gateway.unpackXz(archiveFile.absolutePath, tmpOut.absolutePath)
            isGzMagic(head) -> extractGzip(archiveFile, tmpOut)
            isZipMagic(head) -> extractZip(archiveFile, tmpOut, gateway)
            isElfMagic(head) -> copyRaw(archiveFile, tmpOut)
            else -> false to "Unknown archive format (expected .xz, .gz, .zip, or ELF binary)"
        }

        if (!unpackRes.first) {
            if (tmpOut.exists()) tmpOut.delete()
            return UnpackResult(false, detail = unpackRes.second)
        }

        val elfCheck = inspectElfHeader(tmpOut)
        if (!elfCheck.ok) {
            tmpOut.delete()
            return elfCheck
        }
        if (expectSharedLib == false && elfCheck.isSharedLib) {
            tmpOut.delete()
            return UnpackResult(
                ok = false,
                archLabel = elfCheck.archLabel,
                isSharedLib = true,
                detail = "File is a shared .so library (no PT_INTERP). Import it into FridaGadget or pick a server executable."
            )
        }
        if (expectSharedLib == true && !elfCheck.isSharedLib) {
            tmpOut.delete()
            return UnpackResult(
                ok = false,
                archLabel = elfCheck.archLabel,
                hasInterpreter = elfCheck.hasInterpreter,
                detail = "File is an executable binary, not a shared .so library. Import it under FridaMod or FridaServer."
            )
        }

        if (destBinary.exists()) destBinary.delete()
        if (!tmpOut.renameTo(destBinary)) {
            tmpOut.copyTo(destBinary, overwrite = true)
            tmpOut.delete()
        }
        destBinary.setExecutable(true, false)
        return elfCheck.copy(detail = "Installed ${elfCheck.archLabel} (${destBinary.length()} B)")
    }

    fun inspectElfHeader(file: File): UnpackResult {
        if (!file.exists() || file.length() < 64L) {
            return UnpackResult(false, detail = "Output file too small to be valid ELF")
        }
        val hdr = ByteArray(64)
        FileInputStream(file).use { fis ->
            if (fis.read(hdr) < 60) return UnpackResult(false, detail = "Truncated ELF header")
        }
        if (!isElfMagic(hdr)) {
            return UnpackResult(false, detail = "Unpacked binary failed ELF magic check (0x7F ELF)")
        }
        val eiClass = hdr[4].toInt() and 0xFF
        val bits = when (eiClass) {
            1 -> "ELF32"
            2 -> "ELF64"
            else -> "ELF?"
        }
        val eType = u16(hdr, 16)
        val machine = u16(hdr, 18)
        val abi = when (machine) {
            183 -> "arm64-v8a"
            62 -> "x86_64"
            40 -> "armeabi-v7a"
            3 -> "x86"
            else -> "arch-$machine"
        }
        val phOff = if (eiClass == 2) u64(hdr, 32) else u32(hdr, 28).toLong()
        val phEntSize = if (eiClass == 2) u16(hdr, 54) else u16(hdr, 42)
        val phNum = if (eiClass == 2) u16(hdr, 56) else u16(hdr, 44)
        val hasInterp = scanPtInterp(file, phOff, phEntSize, phNum)
        val shared = (eType == 3 && !hasInterp)
        return UnpackResult(
            ok = true,
            archLabel = "$bits ($abi)",
            sizeBytes = file.length(),
            isSharedLib = shared,
            hasInterpreter = hasInterp
        )
    }

    private fun scanPtInterp(file: File, phOff: Long, entSize: Int, phNum: Int): Boolean {
        if (phOff <= 0L || entSize < 32 || phNum <= 0) return false
        val count = minOf(phNum, 64)
        val need = count * entSize
        if (phOff + need > file.length()) return false
        val table = ByteArray(need)
        java.io.RandomAccessFile(file, "r").use { raf ->
            raf.seek(phOff)
            raf.readFully(table)
        }
        for (i in 0 until count) {
            if (u32(table, i * entSize) == 3) return true
        }
        return false
    }

    private fun u16(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun u32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or
            ((b[o + 3].toInt() and 0xFF) shl 24)

    private fun u64(b: ByteArray, o: Int): Long =
        (u32(b, o).toLong() and 0xFFFFFFFFL) or
            ((u32(b, o + 4).toLong() and 0xFFFFFFFFL) shl 32)

    private fun extractGzip(src: File, dst: File): Pair<Boolean, String> = runCatching {
        val ok = GZIPInputStream(BufferedInputStream(FileInputStream(src))).use { gzin ->
            FileOutputStream(dst).use { out -> copyBounded(gzin, out, MAX_UNPACKED_BYTES) }
        }
        if (ok) true to "Extracted gzip" else {
            dst.delete()
            false to "GZIP output exceeds 256 MiB limit"
        }
    }.getOrElse { false to "GZIP unpack error: ${it.message ?: "corrupt"}" }

    private fun extractZip(src: File, dst: File, gateway: NativeCoreGateway): Pair<Boolean, String> = runCatching {
        var matched = false
        var errMsg = "No ELF binary found inside ZIP archive"
        ZipInputStream(BufferedInputStream(FileInputStream(src))).use { zin ->
            while (true) {
                val entry = zin.nextEntry ?: break
                if (entry.isDirectory) continue
                val tmpEntry = File(dst.parentFile, "${dst.name}.zipentry")
                val underLimit = FileOutputStream(tmpEntry).use { out -> copyBounded(zin, out, MAX_UNPACKED_BYTES) }
                if (!underLimit) {
                    tmpEntry.delete()
                    return@use
                }
                val magic = ByteArray(6)
                FileInputStream(tmpEntry).use { fis -> fis.read(magic) }
                val ok = when {
                    isElfMagic(magic) -> copyRaw(tmpEntry, dst).first
                    isXzMagic(magic) -> gateway.unpackXz(tmpEntry.absolutePath, dst.absolutePath).first
                    isGzMagic(magic) -> extractGzip(tmpEntry, dst).first
                    else -> false
                }
                tmpEntry.delete()
                if (ok) {
                    matched = true
                    break
                }
            }
        }
        if (matched) true to "Extracted ELF from ZIP" else false to errMsg
    }.getOrElse { false to "ZIP unpack error: ${it.message ?: "corrupt"}" }

    private fun copyBounded(input: java.io.InputStream, out: FileOutputStream, maxBytes: Long): Boolean {
        val buf = ByteArray(16384)
        var written = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) return true
            written += n
            if (written > maxBytes) return false
            out.write(buf, 0, n)
        }
    }

    private fun copyRaw(src: File, dst: File): Pair<Boolean, String> = runCatching {
        src.copyTo(dst, overwrite = true)
        true to "Copied ELF"
    }.getOrElse { false to "Copy error: ${it.message ?: "failed"}" }

    private fun isXzMagic(b: ByteArray): Boolean =
        b.size >= 6 && b[0] == 0xFD.toByte() && b[1] == 0x37.toByte() &&
            b[2] == 0x7A.toByte() && b[3] == 0x58.toByte() &&
            b[4] == 0x5A.toByte() && b[5] == 0x00.toByte()

    private fun isGzMagic(b: ByteArray): Boolean =
        b.size >= 2 && b[0] == 0x1F.toByte() && b[1] == 0x8B.toByte()

    private fun isZipMagic(b: ByteArray): Boolean =
        b.size >= 4 && b[0] == 0x50.toByte() && b[1] == 0x4B.toByte() &&
            b[2] == 0x03.toByte() && b[3] == 0x04.toByte()

    private fun isElfMagic(b: ByteArray): Boolean =
        b.size >= 4 && b[0] == 0x7F.toByte() && b[1] == 'E'.code.toByte() &&
            b[2] == 'L'.code.toByte() && b[3] == 'F'.code.toByte()
}
