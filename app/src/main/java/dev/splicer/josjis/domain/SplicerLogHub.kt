package dev.splicer.josjis.domain

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class LogCategory(val tag: String) {
    SCRIPT("SCRIPT"),
    ENGINE("ENGINE"),
    DAEMON("DAEMON"),
    MCP("MCP")
}

data class SplicerLogEntry(
    val id: Long,
    val timestamp: String,
    val category: LogCategory,
    val message: String
)

/**
 * Bounded in-memory live ring buffer for Script Sandbox, Engine, Daemon, and MCP telemetry.
 * Shared across the dedicated Logs screen and the 2-mode Floating Window.
 */
object SplicerLogHub {

    const val MAX_ENTRIES = 250
    private val seq = AtomicLong(0L)
    private val _entries = MutableStateFlow<List<SplicerLogEntry>>(emptyList())
    val entries: StateFlow<List<SplicerLogEntry>> = _entries.asStateFlow()

    fun log(category: LogCategory, message: String) {
        val clean = message.replace('\r', ' ').replace('\n', ' ').trim()
        if (clean.isEmpty()) return
        val stamp = formatNow()
        val entry = SplicerLogEntry(
            id = seq.incrementAndGet(),
            timestamp = stamp,
            category = category,
            message = clean
        )
        _entries.update { cur -> (cur + entry).takeLast(MAX_ENTRIES) }
    }

    fun logLines(category: LogCategory, lines: List<String>) {
        if (lines.isEmpty()) return
        val stamp = formatNow()
        val appended = lines.mapNotNull { raw ->
            val clean = raw.replace('\r', ' ').trim()
            if (clean.isEmpty()) null
            else SplicerLogEntry(seq.incrementAndGet(), stamp, category, clean)
        }
        if (appended.isNotEmpty()) {
            _entries.update { cur -> (cur + appended).takeLast(MAX_ENTRIES) }
        }
    }

    fun clear() {
        _entries.value = emptyList()
    }

    private fun formatNow(): String {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        return fmt.format(Date())
    }
}
