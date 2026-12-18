package dev.splicer.josjis.domain

/**
 * Built-in read-only QA diagnostic observer scripts pre-seeded into ScriptRepository on fresh install.
 * These observers passively log TLS, environment path probes, settings lookups, crypto calls, and HUD
 * telemetry without altering security checks or disabling protections.
 */
object StarterDiagnosticScripts {

    val all: List<HookPreset> = listOf(
        HookPreset(
            id = "diag_tls_handshake_log",
            title = "TLS & Cert Pin Probe Logger",
            subtitle = "Passively logs SSLContext/CertificatePinner checks without altering verification",
            code = """
                // Read-only TLS & certificate diagnostic observer
                console.log("[diag_tls] TLS observer ready (" + (typeof Java !== "undefined" ? "Java" : "sandbox") + ")");
                if (typeof Java !== "undefined" && Java.available) {
                    Java.perform(() => {
                        try {
                            const SSLCtx = Java.use("javax.net.ssl.SSLContext");
                            const initM = SSLCtx.init.overload(
                                "[Ljavax.net.ssl.KeyManager;",
                                "[Ljavax.net.ssl.TrustManager;",
                                "java.security.SecureRandom"
                            );
                            initM.implementation = function (km, tm, sr) {
                                const tmCount = tm ? tm.length : 0;
                                console.log("[diag_tls] SSLContext.init proto=" + this.getProtocol() + " trustManagers=" + tmCount);
                                return initM.call(this, km, tm, sr);
                            };
                        } catch (e) {
                            console.log("[diag_tls] SSLContext unavailable: " + e.message);
                        }
                        try {
                            const Pinner = Java.use("okhttp3.CertificatePinner");
                            const chk = Pinner.check.overload("java.lang.String", "java.util.List");
                            chk.implementation = function (host, certs) {
                                console.log("[diag_tls] OkHttp CertificatePinner.check host=" + host + " chain=" + (certs ? certs.size() : 0));
                                return chk.call(this, host, certs);
                            };
                        } catch (_ignored) {}
                    });
                }
            """.trimIndent()
        ),
        HookPreset(
            id = "diag_env_file_probe_log",
            title = "Root / Env File Probe Logger",
            subtitle = "Logs read-only filesystem probes for su/magisk paths while returning original result",
            code = """
                // Read-only environment file & property probe logger
                const WATCH_TOKENS = ["su", "magisk", "busybox", "zygisk"];
                console.log("[diag_env] Path probe observer ready");
                if (typeof Java !== "undefined" && Java.available) {
                    Java.perform(() => {
                        try {
                            const JFile = Java.use("java.io.File");
                            JFile.exists.implementation = function () {
                                const p = String(this.getAbsolutePath());
                                const res = this.exists();
                                const low = p.toLowerCase();
                                for (let i = 0; i < WATCH_TOKENS.length; i++) {
                                    if (low.indexOf(WATCH_TOKENS[i]) !== -1) {
                                        console.log("[diag_env] File.exists(" + p + ") -> " + res);
                                        break;
                                    }
                                }
                                return res;
                            };
                        } catch (e) {
                            console.log("[diag_env] File observer error: " + e.message);
                        }
                    });
                }
            """.trimIndent()
        ),
        HookPreset(
            id = "diag_adb_settings_log",
            title = "ADB & Dev Settings Probe Logger",
            subtitle = "Logs Settings.Global/Secure reads for adb_enabled without modifying values",
            code = """
                // Read-only Settings.Global / Settings.Secure probe logger
                const SETTINGS_KEYS = ["adb_enabled", "development_settings_enabled", "install_non_market_apps"];
                console.log("[diag_adb] Settings probe observer active");
                if (typeof Java !== "undefined" && Java.available) {
                    Java.perform(() => {
                        try {
                            const Global = Java.use("android.provider.Settings${'$'}Global");
                            const gGetInt = Global.getInt.overload("android.content.ContentResolver", "java.lang.String", "int");
                            gGetInt.implementation = function (cr, key, defVal) {
                                const val = gGetInt.call(this, cr, key, defVal);
                                if (SETTINGS_KEYS.indexOf(String(key)) !== -1) {
                                    console.log("[diag_adb] Global.getInt(" + key + ") -> " + val);
                                }
                                return val;
                            };
                        } catch (e) {
                            console.log("[diag_adb] Global observer note: " + e.message);
                        }
                        try {
                            const Secure = Java.use("android.provider.Settings${'$'}Secure");
                            const sGetInt = Secure.getInt.overload("android.content.ContentResolver", "java.lang.String", "int");
                            sGetInt.implementation = function (cr, key, defVal) {
                                const val = sGetInt.call(this, cr, key, defVal);
                                if (SETTINGS_KEYS.indexOf(String(key)) !== -1) {
                                    console.log("[diag_adb] Secure.getInt(" + key + ") -> " + val);
                                }
                                return val;
                            };
                        } catch (_ignored) {}
                    });
                }
            """.trimIndent()
        ),
        HookPreset(
            id = "diag_crypto_digest_log",
            title = "MessageDigest & Cipher Trace",
            subtitle = "Traces hash algorithms and cipher transformations in QA runs without alteration",
            code = """
                // Read-only JCA MessageDigest & Cipher diagnostic trace
                console.log("[diag_crypto] Crypto diagnostic trace initialized");
                if (typeof Java !== "undefined" && Java.available) {
                    Java.perform(() => {
                        try {
                            const MD = Java.use("java.security.MessageDigest");
                            const mdInst = MD.getInstance.overload("java.lang.String");
                            mdInst.implementation = function (alg) {
                                console.log("[diag_crypto] MessageDigest.getInstance(" + alg + ")");
                                return mdInst.call(this, alg);
                            };
                            const Cipher = Java.use("javax.crypto.Cipher");
                            const cInst = Cipher.getInstance.overload("java.lang.String");
                            cInst.implementation = function (xform) {
                                console.log("[diag_crypto] Cipher.getInstance(" + xform + ")");
                                return cInst.call(this, xform);
                            };
                        } catch (e) {
                            console.log("[diag_crypto] Observer note: " + e.message);
                        }
                    });
                }
            """.trimIndent()
        ),
        HookPreset(
            id = "diag_hud_overlay_demo",
            title = "Floating HUD Telemetry Demo",
            subtitle = "Draws live Splicer HUD primitives & logs host ABI/PID metadata in sandbox",
            code = """
                // Splicer Floating HUD Canvas + Host Telemetry Demo
                const host = (typeof Splicer !== "undefined" && Splicer.host) ? Splicer.host : { packageName: "unknown", abi: "arm64-v8a", pid: 0 };
                console.log("[diag_hud] pkg=" + host.packageName + " abi=" + host.abi + " pid=" + host.pid);
                if (typeof moddraw !== "undefined") {
                    moddraw.clear();
                    moddraw.rect(60, 80, 420, 210, "#2EE59D");
                    moddraw.text(80, 130, "SPLICER QA HUD // " + host.abi, "#FFFFFF");
                    moddraw.line(60, 230, 420, 230, "#00D4FF");
                    moddraw.circle(500, 500, 48, "#2EE59D");
                }
            """.trimIndent()
        )
    )
}
