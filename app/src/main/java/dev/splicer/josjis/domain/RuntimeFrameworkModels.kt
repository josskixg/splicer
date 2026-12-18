package dev.splicer.josjis.domain

enum class FrameworkKind(
    val id: String,
    val title: String,
    val badge: String,
    val stealthFileName: String,
    val isSharedLib: Boolean,
    val assetRole: String,
    val defaultVersion: String,
    val githubRepo: String,
    val description: String
) {
    FRIDA_MOD(
        id = "fridamod",
        title = "FridaMod",
        badge = "Anti-Detect Runtime",
        stealthFileName = "rt_engine_alt",
        isSharedLib = false,
        assetRole = "server",
        defaultVersion = "17.9.1",
        githubRepo = "Ylarod/Florida",
        description = "Stealth-patched Frida runtime (Florida) for anti-detection multi-.js hooks and local server control."
    ),
    FRIDA_SERVER(
        id = "fridaserver",
        title = "FridaServer",
        badge = "Official Daemon",
        stealthFileName = "rt_engine_std",
        isSharedLib = false,
        assetRole = "server",
        defaultVersion = "16.7.19",
        githubRepo = "frida/frida",
        description = "Official upstream Frida server daemon supporting spawn and attach modes over loopback or ADB."
    ),
    FRIDA_INJECT(
        id = "fridainject",
        title = "FridaInject",
        badge = "On-Device Injector",
        stealthFileName = "rt_inject_cli",
        isSharedLib = false,
        assetRole = "inject",
        defaultVersion = "16.7.19",
        githubRepo = "frida/frida",
        description = "Standalone on-device CLI injector (frida-inject / florida-inject) to spawn or attach bound .js bundles without a PC."
    ),
    FRIDA_GADGET(
        id = "fridagadget",
        title = "FridaGadget",
        badge = "Non-Root Shared .so",
        stealthFileName = "librt_bridge.so",
        isSharedLib = true,
        assetRole = "gadget",
        defaultVersion = "16.7.19",
        githubRepo = "frida/frida",
        description = "Shared library gadget for non-root debuggable/repacked APKs running autonomous multi-.js script bundles."
    );

    companion object {
        fun fromId(id: String): FrameworkKind? = entries.firstOrNull { it.id == id }
    }
}

enum class GadgetMode(val id: String, val label: String) {
    SCRIPT_AUTONOMOUS("script", "Autonomous Multi-.js"),
    LISTEN_SOCKET("listen", "Listen 127.0.0.1");

    companion object {
        fun fromId(id: String): GadgetMode = entries.firstOrNull { it.id == id } ?: SCRIPT_AUTONOMOUS
    }
}

data class FrameworkItemState(
    val kind: FrameworkKind,
    val installed: Boolean = false,
    val enabled: Boolean = false,
    val running: Boolean = false,
    val installedVersion: String = "",
    val targetVersionInput: String = "latest",
    val customUrl: String = "",
    val binarySizeBytes: Long = 0L,
    val elfArchLabel: String = "",
    val listenPort: Int = 27042,
    val pid: Int = 0,
    val busy: Boolean = false,
    val progressText: String = "",
    val gadgetMode: GadgetMode = GadgetMode.SCRIPT_AUTONOMOUS,
    val lastStatus: String = ""
)

fun buildGadgetConfigJson(
    mode: GadgetMode,
    port: Int,
    scriptFileName: String = "librt_bridge.script.so"
): String = when (mode) {
    GadgetMode.SCRIPT_AUTONOMOUS -> """
        {
          "interaction": {
            "type": "script",
            "path": "$scriptFileName",
            "on_change": "reload"
          }
        }
    """.trimIndent()
    GadgetMode.LISTEN_SOCKET -> """
        {
          "interaction": {
            "type": "listen",
            "address": "127.0.0.1",
            "port": $port,
            "on_port_conflict": "pick-next",
            "on_load": "wait"
          }
        }
    """.trimIndent()
}
