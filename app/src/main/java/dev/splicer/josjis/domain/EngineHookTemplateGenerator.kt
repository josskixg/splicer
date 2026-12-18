package dev.splicer.josjis.domain

/**
 * Generates clean (100/100 audit score), sandbox-safe, engine-aware Frida/Splicer `.js`
 * starter templates tailored to an app's detected APK runtime/engine.
 */
object EngineHookTemplateGenerator {

    fun generateForReport(report: ApkForensicsReport): Pair<String, String> {
        val pkg = report.packageName.ifBlank { "com.target.app" }
        val slug = pkg.substringAfterLast('.').lowercase()
            .replace(Regex("[^a-z0-9_]+"), "_")
            .trim('_')
            .ifBlank { "target" }

        return when (report.detectedEngine) {
            "Unity IL2CPP" -> "il2cpp_$slug" to il2cppTemplate(pkg, report)
            "Unreal Engine 4/5" -> "ue_$slug" to unrealTemplate(pkg, report)
            "Flutter (Dart AOT)" -> "flutter_$slug" to flutterTemplate(pkg)
            "Native C/C++ (NDK)", "Godot Engine" -> "native_$slug" to nativeTemplate(pkg, report)
            else -> "hook_$slug" to managedTemplate(pkg, report.detectedEngine)
        }
    }

    private fun il2cppTemplate(pkg: String, report: ApkForensicsReport): String = """
        // Target: $pkg · Engine: ${report.detectedEngine} · Metadata: ${report.il2cppMetadataStatus}
        const TARGET_SO = "libil2cpp.so";
        const RVA_TARGET = 0x0; // FILL: method RVA from Il2CppDumper script.json or Tools -> Symbols
        console.log("[il2cpp] attach target=$pkg so=" + TARGET_SO);

        if (typeof Module !== "undefined" && typeof Module.findBaseAddress === "function") {
            const base = Module.findBaseAddress(TARGET_SO);
            const initPtr = Module.findExportByName(TARGET_SO, "il2cpp_init");
            const domainPtr = Module.findExportByName(TARGET_SO, "il2cpp_domain_get");
            console.log("[il2cpp] base=" + base + " init=" + initPtr + " domain=" + domainPtr);
            if (base && RVA_TARGET > 0 && typeof Interceptor !== "undefined") {
                Interceptor.attach(base.add(RVA_TARGET), {
                    onEnter(args) { console.log("[il2cpp] hit RVA 0x" + RVA_TARGET.toString(16)); }
                });
            }
        }
        if (typeof moddraw !== "undefined") {
            moddraw.clear();
            moddraw.rect(40, 60, 460, 150, "#2EE59D");
            moddraw.text(60, 112, "IL2CPP // $pkg", "#FFFFFF");
        }
    """.trimIndent()

    private fun unrealTemplate(pkg: String, report: ApkForensicsReport): String {
        val ueLib = report.nativeLibs.map { it.name }.firstOrNull { it == "libUnreal.so" || it == "libUE4.so" } ?: "libUE4.so"
        return """
            // Target: $pkg · Engine: ${report.detectedEngine} · Module: $ueLib
            const TARGET_SO = "$ueLib";
            const RVA_GWORLD = 0x0; // FILL: GWorld RVA from Dumper-7 or Tools -> Symbols
            console.log("[ue] attach target=$pkg so=" + TARGET_SO);

            if (typeof Module !== "undefined" && typeof Module.findBaseAddress === "function") {
                const base = Module.findBaseAddress(TARGET_SO);
                console.log("[ue] base=" + base);
                if (base && RVA_GWORLD > 0) {
                    const gWorldPtr = base.add(RVA_GWORLD).readPointer();
                    console.log("[ue] GWorld=" + gWorldPtr);
                }
            }
            if (typeof moddraw !== "undefined") {
                moddraw.clear();
                moddraw.rect(40, 60, 460, 150, "#2EE59D");
                moddraw.text(60, 112, "UE // $pkg", "#FFFFFF");
            }
        """.trimIndent()
    }

    private fun flutterTemplate(pkg: String): String = """
        // Target: $pkg · Engine: Flutter (Dart AOT)
        const TARGET_SO = "libapp.so";
        const RVA_TARGET = 0x0; // FILL: Dart function offset relative to libapp.so
        console.log("[flutter] attach target=$pkg so=" + TARGET_SO);

        if (typeof Module !== "undefined" && typeof Module.findBaseAddress === "function") {
            const base = Module.findBaseAddress(TARGET_SO);
            const snapSym = Module.findExportByName(TARGET_SO, "_kDartIsolateSnapshotInstructions");
            console.log("[flutter] base=" + base + " isolateSnap=" + snapSym);
            if (base && RVA_TARGET > 0 && typeof Interceptor !== "undefined") {
                Interceptor.attach(base.add(RVA_TARGET), {
                    onEnter(args) { console.log("[flutter] hit RVA 0x" + RVA_TARGET.toString(16)); }
                });
            }
        }
        if (typeof moddraw !== "undefined") {
            moddraw.clear();
            moddraw.rect(40, 60, 460, 150, "#2EE59D");
            moddraw.text(60, 112, "FLUTTER // $pkg", "#FFFFFF");
        }
    """.trimIndent()

    internal fun pickPrimaryAppSo(pkg: String, nativeLibs: List<ApkNativeLibEntry>): String {
        val byName = nativeLibs
            .groupBy { it.name }
            .mapValues { (_, list) -> list.maxOf { it.uncompressedSize } }
        if (byName.isEmpty()) return "libnative.so"

        val stopWords = setOf("com", "org", "net", "dev", "app", "android", "client", "game", "google")
        val tokens = pkg.lowercase().split('.').filter { it.length >= 3 && it !in stopWords }
        val appCandidates = byName.filterKeys { !isMiddlewareSo(it) }
        val pool = if (appCandidates.isNotEmpty()) appCandidates else byName

        val pkgMatched = pool.filterKeys { name ->
            val lower = name.lowercase()
            tokens.any { lower.contains(it) }
        }
        val bestPool = if (pkgMatched.isNotEmpty()) pkgMatched else pool
        return bestPool.entries
            .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
            .first()
            .key
    }

    private fun isMiddlewareSo(name: String): Boolean {
        val staticKnown = setOf(
            "libc++_shared.so",
            "libunwindstack.so",
            "libomp.so",
            "libRSSupport.so",
            "librsjni.so",
            "libcrashlytics.so",
            "libflutter.so"
        )
        return name.startsWith("libandroidx.") ||
            name.startsWith("libdatastore_") ||
            name.startsWith("libconscrypt") ||
            name.startsWith("libVkLayer") ||
            name in staticKnown
    }

    private fun nativeTemplate(pkg: String, report: ApkForensicsReport): String {
        val primarySo = pickPrimaryAppSo(pkg, report.nativeLibs)
        return """
            // Target: $pkg · Engine: ${report.detectedEngine} · Module: $primarySo
            const TARGET_SO = "$primarySo";
            const RVA_TARGET = 0x0; // FILL: RVA from Tools -> Symbols
            console.log("[native] attach target=$pkg so=" + TARGET_SO);

            if (typeof Module !== "undefined" && typeof Module.findBaseAddress === "function") {
                const base = Module.findBaseAddress(TARGET_SO);
                console.log("[native] base=" + base);
                if (base && typeof Module.enumerateExportsSync === "function") {
                    const exps = Module.enumerateExportsSync(TARGET_SO).slice(0, 8);
                    console.log("[native] top exports=" + exps.map(e => e.name).join(", "));
                }
                if (base && RVA_TARGET > 0 && typeof Interceptor !== "undefined") {
                    Interceptor.attach(base.add(RVA_TARGET), {
                        onEnter(args) { console.log("[native] hit RVA 0x" + RVA_TARGET.toString(16)); }
                    });
                }
            }
            if (typeof moddraw !== "undefined") {
                moddraw.clear();
                moddraw.rect(40, 60, 460, 150, "#2EE59D");
                moddraw.text(60, 112, "NATIVE // $primarySo", "#FFFFFF");
            }
        """.trimIndent()
    }

    private fun managedTemplate(pkg: String, engine: String): String = """
        // Target: $pkg · Engine: $engine
        console.log("[splicer] attach target=$pkg engine=$engine");
        if (typeof Splicer !== "undefined" && Splicer.bus) {
            Splicer.bus.attach("android.app.Activity.onResume", "$pkg", 10);
        }
        if (typeof Java !== "undefined" && Java.available) {
            Java.perform(function () {
                console.log("[Java] VM attached inside $pkg");
            });
        }
        if (typeof moddraw !== "undefined") {
            moddraw.clear();
            moddraw.rect(40, 60, 460, 150, "#2EE59D");
            moddraw.text(60, 112, "HOOK // $pkg", "#FFFFFF");
        }
    """.trimIndent()
}
