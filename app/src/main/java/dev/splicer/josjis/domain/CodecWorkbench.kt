package dev.splicer.josjis.domain

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.CRC32

data class CodecInspection(
    val utf8: String = "",
    val hex: String = "",
    val base64: String = "",
    val crc32Hex: String = "00000000",
    val md5Hex: String = "",
    val sha256Hex: String = "",
    val int32LeHex: String = "n/a",
    val float32LeHex: String = "n/a",
    val xorPreview: String = "",
    val error: String = ""
)

/**
 * Pure JVM-testable Binary Codec, Hash & Numeric Endianness Workbench.
 */
object CodecWorkbench {

    fun inspectInput(
        input: String,
        inputMode: String,
        xorKeyHex: String = "00"
    ): CodecInspection {
        val (bytes, parseErr) = decodeByMode(input, inputMode)
        if (parseErr.isNotEmpty()) {
            return CodecInspection(error = parseErr)
        }

        val utf8 = String(bytes, StandardCharsets.UTF_8)
        val hex = bytes.joinToString(" ") { "%02X".format(it) }
        val b64 = Base64.getEncoder().encodeToString(bytes)

        val crc = CRC32().apply { update(bytes) }.value
        val crcHex = "%08X".format(crc)
        val md5 = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
        val sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        val pad = ByteArray(4)
        bytes.copyInto(pad, endIndex = minOf(bytes.size, 4))
        val leInt = ByteBuffer.wrap(pad).order(ByteOrder.LITTLE_ENDIAN).int
        val leFloat = ByteBuffer.wrap(pad).order(ByteOrder.LITTLE_ENDIAN).float
        val floatStr = if (leFloat.isFinite()) "%.4f".format(leFloat) else "NaN/Inf"

        val xorByte = (xorKeyHex.trim().removePrefix("0x").toIntOrNull(16) ?: 0) and 0xFF
        val xorOut = bytes.map { ((it.toInt() and 0xFF) xor xorByte).toByte() }.toByteArray()
        val xorHex = xorOut.joinToString(" ") { "%02X".format(it) }

        return CodecInspection(
            utf8 = utf8,
            hex = hex,
            base64 = b64,
            crc32Hex = crcHex,
            md5Hex = md5,
            sha256Hex = sha256,
            int32LeHex = "$leInt (0x${leInt.toUInt().toString(16).uppercase()})",
            float32LeHex = floatStr,
            xorPreview = xorHex
        )
    }

    private fun decodeByMode(input: String, mode: String): Pair<ByteArray, String> {
        return when (mode.uppercase()) {
            "HEX" -> {
                val clean = input.replace(Regex("[\\s,:-]+"), "").removePrefix("0x").removePrefix("0X")
                if (clean.length % 2 != 0 || !clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                    return ByteArray(0) to "Invalid even-length hex string"
                }
                val out = ByteArray(clean.length / 2)
                for (i in out.indices) {
                    out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                }
                out to ""
            }
            "BASE64" -> {
                runCatching { Base64.getDecoder().decode(input.trim()) to "" }
                    .getOrElse { ByteArray(0) to "Invalid Base64 input" }
            }
            else -> input.toByteArray(StandardCharsets.UTF_8) to ""
        }
    }
}
