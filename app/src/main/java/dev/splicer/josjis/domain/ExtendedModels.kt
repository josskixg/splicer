package dev.splicer.josjis.domain

data class HookBusNodeInfo(
    val id: Long,
    val target: String,
    val module: String,
    val priority: Int,
    val enabled: Boolean,
    val state: String
)

data class HookBusState(
    val activeCount: Int = 0,
    val nodes: List<HookBusNodeInfo> = emptyList()
) {
    companion object {
        fun fromJson(json: String): HookBusState {
            val m = MiniJson.parseObject(json)
            val rawNodes = m["nodes"] as? List<*> ?: emptyList<Any?>()
            val list = rawNodes.mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                val row = item as? Map<String, Any?> ?: return@mapNotNull null
                HookBusNodeInfo(
                    id = row.long("id"),
                    target = row.str("target"),
                    module = row.str("module"),
                    priority = row.int("priority", 100),
                    enabled = row.bool("enabled"),
                    state = row.str("state")
                )
            }
            return HookBusState(activeCount = m.int("activeCount"), nodes = list)
        }
    }
}

data class DaemonStatusInfo(
    val running: Boolean = false,
    val pid: Int = 0,
    val uid: Int = 0,
    val watcherBackend: String = "offline",
    val watchedPackages: List<String> = emptyList(),
    val error: String = ""
) {
    companion object {
        fun fromJson(json: String): DaemonStatusInfo {
            val m = MiniJson.parseObject(json)
            val ok = m.bool("ok")
            val watched = (m["watched"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
            return DaemonStatusInfo(
                running = ok,
                pid = m.int("pid"),
                uid = m.int("uid"),
                watcherBackend = if (ok) m.str("watcherBackend", "proc_poll") else "offline",
                watchedPackages = watched,
                error = m.str("error")
            )
        }
    }
}

data class OverlayPrimitiveInfo(
    val kind: String,
    val x: Float,
    val y: Float,
    val x2: Float,
    val y2: Float,
    val radius: Float,
    val color: String,
    val label: String
)

data class OverlayFrameState(
    val frameSeq: Long = 0,
    val primitives: List<OverlayPrimitiveInfo> = emptyList()
) {
    companion object {
        fun fromJson(json: String): OverlayFrameState {
            val m = MiniJson.parseObject(json)
            val raw = m["primitives"] as? List<*> ?: emptyList<Any?>()
            val items = raw.mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                val r = item as? Map<String, Any?> ?: return@mapNotNull null
                OverlayPrimitiveInfo(
                    kind = r.str("kind", "text"),
                    x = (r["x"] as? Number)?.toFloat() ?: 0f,
                    y = (r["y"] as? Number)?.toFloat() ?: 0f,
                    x2 = (r["x2"] as? Number)?.toFloat() ?: 0f,
                    y2 = (r["y2"] as? Number)?.toFloat() ?: 0f,
                    radius = (r["radius"] as? Number)?.toFloat() ?: 0f,
                    color = r.str("color", "#00E5FF"),
                    label = r.str("label")
                )
            }
            return OverlayFrameState(frameSeq = m.long("frameSeq"), primitives = items)
        }
    }
}

data class SavedScriptItem(
    val id: String,
    val name: String,
    val targetPackage: String,
    val code: String,
    val updatedAtMs: Long
)
