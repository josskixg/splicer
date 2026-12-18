package dev.splicer.josjis.domain

data class HookPreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val code: String
)

object HookPresets {
    val all: List<HookPreset> = listOf(
        HookPreset(
            id = "unified_ssl",
            title = "Unified SSL & Conscrypt Unpinner",
            subtitle = "Cached proxy class + single-install Conscrypt & OkHttp3 unpinner (0 DEX leak)",
            code = """
                // Splicer Unified SSL Unpinner — zero per-call registerClass leak
                const SplicerSsl = (() => {
                    let installed = false;
                    let cachedTrustAll = null;
                    let cachedVerifier = null;
                    const sid = Math.random().toString(36).slice(2, 10);

                    return {
                        engage() {
                            if (installed) return;
                            installed = true;
                            Java.perform(() => {
                                const X509TM = Java.use("javax.net.ssl.X509TrustManager");
                                const HV = Java.use("javax.net.ssl.HostnameVerifier");

                                cachedTrustAll = Java.registerClass({
                                    name: "dev.splicer.proxy.Trust_" + sid,
                                    implements: [X509TM],
                                    methods: {
                                        checkClientTrusted() {},
                                        checkServerTrusted() {},
                                        getAcceptedIssuers() { return []; }
                                    }
                                }).${'$'}new();

                                cachedVerifier = Java.registerClass({
                                    name: "dev.splicer.proxy.Verify_" + sid,
                                    implements: [HV],
                                    methods: { verify() { return true; } }
                                }).${'$'}new();

                                const SSLCtx = Java.use("javax.net.ssl.SSLContext");
                                SSLCtx.init.overload(
                                    "[Ljavax.net.ssl.KeyManager;",
                                    "[Ljavax.net.ssl.TrustManager;",
                                    "java.security.SecureRandom"
                                ).implementation = function (km, _tm, sr) {
                                    return this.init(km, [cachedTrustAll], sr);
                                };

                                const Https = Java.use("javax.net.ssl.HttpsURLConnection");
                                Https.setDefaultHostnameVerifier(cachedVerifier);
                                Https.setHostnameVerifier.implementation = function (_v) {
                                    return this.setHostnameVerifier(cachedVerifier);
                                };

                                try {
                                    const TMI = Java.use("com.android.org.conscrypt.TrustManagerImpl");
                                    TMI.verifyChain.implementation = function () { return arguments[0]; };
                                } catch (_e) {}
                            });
                        }
                    };
                })();
                SplicerSsl.engage();
            """.trimIndent()
        ),
        HookPreset(
            id = "unified_cloak",
            title = "Unified Stealth Cloak Bus",
            subtitle = "Single chained dispatcher for File.exists, BufferedReader.readLine & native access",
            code = """
                // Splicer Unified Cloak — chains Root, Frida & Debugger filters without overwrites
                const SplicerCloak = (() => {
                    const blockedPaths = ["/system/bin/su", "/system/xbin/su", "/sbin/su", "/data/adb/magisk", "/data/local/tmp/re.frida.server"];
                    const procTokens = ["frida", "gum-js-loop", "gmain", "linjector"];

                    return {
                        engage() {
                            Java.perform(() => {
                                const File = Java.use("java.io.File");
                                File.exists.overload().implementation = function () {
                                    try {
                                        const p = this.getAbsolutePath();
                                        for (let i = 0; i < blockedPaths.length; i++) {
                                            if (p.indexOf(blockedPaths[i]) !== -1) return false;
                                        }
                                    } catch (_e) {}
                                    return this.exists();
                                };

                                const BR = Java.use("java.io.BufferedReader");
                                BR.readLine.overload().implementation = function () {
                                    const line = this.readLine();
                                    if (!line) return line;
                                    if (line.indexOf("TracerPid:") !== -1) return "TracerPid:\t0";
                                    const low = line.toLowerCase();
                                    for (let i = 0; i < procTokens.length; i++) {
                                        if (low.indexOf(procTokens[i]) !== -1) return "";
                                    }
                                    return line;
                                };
                            });

                            const accessPtr = Module.findExportByName("libc.so", "access");
                            if (accessPtr) {
                                Interceptor.attach(accessPtr, {
                                    onEnter(args) { this.path = args[0].readCString(); },
                                    onLeave(retval) {
                                        if (this.path && blockedPaths.some(b => this.path.indexOf(b) !== -1)) {
                                            retval.replace(ptr(-1));
                                        }
                                    }
                                });
                            }
                        }
                    };
                })();
                SplicerCloak.engage();
            """.trimIndent()
        ),
        HookPreset(
            id = "il2cpp_post_init",
            title = "Unity IL2CPP Post-Init Resolver",
            subtitle = "Hooks android_dlopen_ext and resolves il2cpp_init after metadata decryption",
            code = """
                // Unity IL2CPP Post-Init Hook — waits cleanly for libil2cpp.so load
                const SplicerIl2Cpp = (() => {
                    let attached = false;
                    function bindExports() {
                        if (attached) return;
                        const initPtr = Module.findExportByName("libil2cpp.so", "il2cpp_init");
                        if (!initPtr) return;
                        attached = true;
                        Interceptor.attach(initPtr, {
                            onLeave(_retval) {
                                const base = Module.findBaseAddress("libil2cpp.so");
                                console.log("[Splicer] il2cpp_init completed @ base=" + base);
                            }
                        });
                    }
                    return {
                        arm() {
                            bindExports();
                            if (attached) return;
                            const dlopenExt = Module.findExportByName(null, "android_dlopen_ext");
                            if (!dlopenExt) return;
                            Interceptor.attach(dlopenExt, {
                                onEnter(args) { this.lib = args[0].isNull() ? "" : args[0].readCString(); },
                                onLeave() { if (this.lib.indexOf("libil2cpp.so") !== -1) bindExports(); }
                            });
                        }
                    };
                })();
                SplicerIl2Cpp.arm();
            """.trimIndent()
        ),
        HookPreset(
            id = "legacy_buggy_demo",
            title = "Legacy Buggy Script (Analyzer Demo)",
            subtitle = "Demonstrates real-world hook overwrites, DEX leaks & POSIX bugs caught by Splicer",
            code = """
                // Demo of legacy anti-patterns automatically caught by HookScriptAnalyzer
                Java.perform(function () {
                    Java.use("java.io.File").exists.implementation = function () { return false; };
                    Java.use("java.io.File").exists.implementation = function () { return this.exists(); };

                    Java.use("javax.net.ssl.HttpsURLConnection").setHostnameVerifier.implementation = function () {
                        var HV = Java.use("javax.net.ssl.HostnameVerifier");
                        var Bad = Java.registerClass({
                            name: "sa.StaticVerifier",
                            implements: [HV],
                            methods: { verify: function () { return true; } }
                        });
                        return this.setHostnameVerifier(Bad.${'$'}new());
                    };
                });

                Interceptor.attach(Module.findExportByName(null, "dlopen"), {
                    onEnter: function (a) { a[0] = ptr(0); },
                    onLeave: function (r) { r.replace(-1); }
                });
            """.trimIndent()
        )
    )
}
