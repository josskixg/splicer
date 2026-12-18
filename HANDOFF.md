# HANDOFF.md — Splicer (`dev.splicer.josjis`)

Dokumen serah-terima ini merangkum **Splicer `v0.1.0` (`dev.splicer.josjis`)** pasca-penyederhanaan alur UI bergaya JsHook (`Home`, `Apps`, `Scripts`, `Tools`, `Logs`), perbaikan dekoder `.xz` & peluncur server `FridaMod`, serta penambahan 5 skrip diagnostik bawaan (*read-only observers*).

---

## 1. Pembaruan Terakhir

### Streamlined JsHook-Style UI (`<= 350` baris/file)
- **Navigasi & Halaman Khusus (`SplicerNavigation.kt`, `SplicerApp.kt`, `SplicerUiState.kt`)**: Urutan 5 tab utama menjadi `0=Home`, `1=Apps`, `2=Scripts`, `3=Tools`, `4=Logs`, ditambah `showFrameworkPage` (`← Framework`) dan `isScriptEditorOpen` (`← Back`, `Test`, `Save`).
- **`Home` (`CoreEngineScreen.kt`) & `FrameworkManagerPanel.kt`**: Dashboard bersih berisi banner status aktivasi + tombol kontrol langsung, toggle cepat **Floating HUD Window** dan **Loopback MCP**, grid navigasi `2x2` (`Framework`, `Apps`, `Scripts`, `Tools`), serta `Device Info`.
- **`Apps` (`TargetsScreen.kt` & `TargetForensicsSheet.kt`)**: Bar status runtime 1 baris ringkas, tab `User | System`, aplikasi ter-arm/terikat diurutkan paling atas; bottom sheet menempatkan toggle `Scope` & `Hooked .js Scripts` di atas, dengan **APK Forensics & Native `.so`** dapat diperluas (*collapsible*).
- **`Scripts` (`ScriptStorePanel.kt` & `HookLabScreen.kt`)**: Dibuka langsung ke daftar `.js` yang bersih (tap baris membuka Editor `←` / `Test` / `Save` dengan tab `Code | Console | Classes`; menu `⋮` per file berisi `Edit`, `Bind to APKs`, `Global Scope`, `Rename`, `Export`, `Delete`).
- **`Tools` (`BinaryLabScreen.kt`)**: Tab ke-5 `Engine & HUD` menampung Self-Splice PoC, AOB Scanner, Hook Bus & Floating HUD Preview, serta `/proc/self/maps`.

### Perbaikan Ekstraktor `.xz`, Validasi ELF `PT_INTERP`, & Peluncur `FridaMod`
- **C++20 `.xz` (`xz_lzma2.cpp`, `xz_unpack.cpp`)**: Menaikkan batas kamus LZMA2 ke `128 MiB` (`prop == 40U`) dan menghapus `rc.Normalize()` berlebih di akhir chunk terkompresi agar tidak memicu false-positive `corrupt` saat stream tepat habis.
- **`RuntimeArchiveUnpacker.kt`**: Parsing Program Headers ELF32/64 untuk mendeteksi `PT_INTERP` (`isSharedLib = eType == 3 && !hasInterpreter`) dan menolak `.so` di slot server atau executable di slot `FridaGadget`.
- **`FrameworkDownloadClient.kt` & `RuntimeFrameworkManager.kt`**: Menghapus URL fallback fiktif `17.9.10` pada `Ylarod/Florida` (mengembalikan pesan HTTP/tag/import yang jelas saat API terbatasi); peluncur `startServer` memakai stdin `su`, `pidof`/`kill -9` (menggantikan `pkill -f` yang membunuh subshell sendiri), `cat > tmp && mv` anti-`ETXTBSY`, `nohup ... > log 2>&1` + polling loopback `2.5s` dengan error log ditampilkan di status & `Logs`.

### Starter Diagnostic Scripts (`StarterDiagnosticScripts.kt`)
- Menambahkan 5 skrip observer *read-only* bawaan yang terisi otomatis pada instalasi baru (`diag_tls_handshake_log`, `diag_env_file_probe_log`, `diag_adb_settings_log`, `diag_crypto_digest_log`, `diag_hud_overlay_demo`) dengan dukungan `Restore Starter Scripts`. Tidak menyediakan payload bypass proteksi keamanan.

### De-Slop Native Material 3 UI & Minimal-Footprint Architecture (`PLAN.md` Phase 1–3)
- **Native M3 Shell & Dynamic Color (`Theme.kt`, `SplicerNavigation.kt`, `SplicerWidgets.kt`, `SplicerTabsAndMetrics.kt`)**: Menghapus capsule pill bottom bar & kotak ber-border per item; memakai M3 `NavigationBar`, M3 `SecondaryTabRow`/`SecondaryScrollableTabRow`, Dynamic Color Android 12+, top bar judul + maksimal 2 ikon (`Floating Window` + menu `⋮`), serta `FlatDivider` + `SectionLabel`.
- **Layar Tenang & Ramping (`CoreEngineScreen.kt`, `TargetsScreen.kt`, `ScriptStorePanel.kt`)**: Menghapus grid 2×2 redundant di `Home`; daftar `Home`, `Apps`, dan `Scripts` memakai baris datar native + 1 FAB `+` di `Scripts`.
- **Clean Footprint & Trimming (`assets/runtime/rt_*`, `proguard-rules.pro`, `CMakeLists.txt`, `LauncherAliasController.kt`, `AndroidManifest.xml`)**: Rename aset ke `rt_core.js`/`rt_compat.js`/`rt_env.js`/`rt_meta.js`/`rt_cli.js`/`rt_presets.json`, hapus blanket `-keep` pada `domain.**`, nonaktifkan build default `libsplicerd.so` + aktifkan `--gc-sections` (APK ~360 KB lebih kecil di 3 ABI), migrasi direktori ke `ws_scripts`/`ws_rt`/`ws_out`, tambah `Wipe Temp & Logs`, serta alias launcher opsional `SysNotes`.

### Perbaikan Bug Uji Kasus AVD (`splicer_api35`)
- **Unduhan `FridaMod` (`Ylarod/Florida`) (`RuntimeFrameworkModels.kt`, `FrameworkDownloadClient.kt`)**: Rilis `Ylarod/Florida` `17.10`–`17.32.1` tidak melampirkan asset biner di GitHub; `defaultVersion` diperbarui ke `17.9.1` dengan fallback otomatis ke tag `defaultVersion` saat `releases/latest` kosong, pencocokan role ketat (`server`/`inject`/`gadget`), penolakan `.a.` / `.tar.`, dan regex arsitektur tepat `android-${arch}(?:\.|-|$)`.
- **Bottom Sheet `Apps` (`TargetForensicsSheet.kt`, `TargetScriptsSection.kt`)**: Memakai `rememberModalBottomSheetState(skipPartiallyExpanded = true)` dan daftar skrip datar dengan `FlatDivider` agar seluruh tombol aksi langsung terlihat.
- **Wrapping Teks Log & Status (`FrameworkManagerPanel.kt`, `HookLabSubPanels.kt`, `RuntimeLogsPanel.kt`)**: Mengganti `CodeSurface(scrollable = true)` ke `scrollable = false` agar status/console/log terbungkus rapi.

### Audit Posisi UI, Unduhan URL (`🔗`), `FridaInject`, & Template Per-Engine
- **5 Perbaikan Alignment & Jarak UI**: Menghilangkan header ganda (`SplicerApp.kt` menyembunyikan `SplicerTopBar` pada `Framework Runtime` & `Script Editor`) + set `WindowInsets(0, 0, 0, 0)` pada inner `TopAppBar` (`CoreEngineScreen.kt`, `HookLabScreen.kt`) agar bar berada tepat di `y=175`; menyamakan rel kiri/kanan `16.dp` + checkbox flush kiri `0.dp` pada `TargetScriptsSection.kt`; menyeragamkan tab *edge-to-edge* di `BinaryLabScreen.kt` (split `BinaryElfSubPanels.kt`) & `McpSecurityScreen.kt` (`edgePadding = 16.dp` di `SplicerTabsAndMetrics.kt`); menyelaraskan poros vertikal `⋮` di `ScriptStorePanel.kt`; menambah `FlatDivider()` penutup kontrol `Home` & padding footer `OverlayWindowViews.kt`.
- **Unduhan URL Langsung & Fork GitHub (`RemoteUrlResolver.kt`, `FrameworkUrlDialog.kt`, `ScriptStoreDialogs.kt`, `FrameworkDownloadClient.kt`, `HookLabStorageDelegate.kt`)**: Ikon `🔗` di `Framework Runtime` (`Install Runtime from URL` + tombol `Paste`) dan `Scripts` (`Import .js from URL` + `Paste`) mendukung link langsung, auto-konversi `github.com/.../blob/...` -> `raw.githubusercontent.com/...` & `gist.github.com/...` -> `/raw`, auto-resolve URL rilis/tag fork GitHub, dan proteksi gagal cepat bila URL mengembalikan halaman HTML (`text/html`).
- **On-Device `FridaInject` (`RuntimeFrameworkModels.kt`, `OnDeviceInjector.kt`, `TargetScriptDelegate.kt`)**: Slot ke-4 runtime (`rt_inject_cli`, role `inject`) dengan aksi `Inject Live (su)` / `Stop Live Inject` (root) atau `Copy Inject CLI` (`adb push` + `-f <pkg> -s <bundle.js>`).
- **Template Hook Per-Engine (`EngineHookTemplateGenerator.kt`)**: Tombol `New .js for App` menghasilkan & mengikat template khusus `Unity IL2CPP`, `Unreal Engine 4/5`, `Flutter (Dart AOT)`, `Native C/C++ (NDK)` / `Godot`, atau `Managed` ber-guard `// FILL` + `RVA > 0` (`100/100` static audit).

### Perbaikan Bug/Risiko & Onboarding Tutorial 4 Langkah
- **Pemilihan `.so` Utama (`EngineHookTemplateGenerator.kt`)**: `pickPrimaryAppSo` menyingkirkan `.so` middleware/Jetpack (`libandroidx.*`, `libc++_shared.so`, dll.), memprioritaskan kecocokan token package + ukuran biner terbesar sehingga `dev.splicer.josjis` memilih `libsplicer.so` (bukan `libandroidx.graphics.path.so`).
- **Deteksi ESM Unbundled (`HookAuditRules.kt`, `HookScriptAnalyzer.kt`)**: `UnbundledEsModuleRule` memberi peringatan `ESM_UNBUNDLED_MODULE` (`-12`, skor `88/100`) untuk `import`/`export` mentah yang memerlukan bundling sebelum injeksi.
- **Stop Silent Auto-Bind & Varian URL Gist (`ScriptStorePanel.kt`, `HookLabStorageDelegate.kt`, `RemoteUrlResolver.kt`)**: Skrip baru/impor tanpa `// @target` tidak lagi otomatis mengikat ke app urutan pertama; Gist anonim/trailing-slash & fragmen `#file-...` kini diselesaikan otomatis ke `/raw` dan nama `.js` yang tepat.
- **Hardening SELinux Staging (`OnDeviceInjector.kt`, `RuntimeFrameworkManager.kt`)**: Staging `/data/local/tmp` memakai `chown 0:2000`, `chcon u:object_r:system_file:s0` (biner) / `shell_data_file` (skrip) atau `restorecon`, plus deteksi pesan `avc: denied` / `Permission denied`.
- **Onboarding Guide & Preferensi Persisten (`OnboardingGuideDialog.kt`, `SplicerPrefsStore.kt`, `DaemonActionDelegate.kt`, `SplicerNavigation.kt`, `SplicerApp.kt`)**: Dialog M3 4 langkah muncul otomatis pada peluncuran perdana (`1. Pilih Runtime` -> `2. Siapkan Skrip .js` -> `3. Ikat ke Target APK` -> `4. Tools, HUD & MCP`), status onboarding & `ThemeMode` tersimpan di `SharedPreferences`, dan panduan dapat dibuka ulang kapan saja via menu `⋮ -> Quick-Start Guide`.

### Keystore Produksi Permanen, Dukungan Shizuku & Shizuku-Next, serta Eksekutor Terpadu
- **Keystore Produksi Permanen (`keystore/splicer-release.jks`, `.gitignore`, `local.properties`, `app/build.gradle.kts`, `app/proguard-rules.pro`)**: Keystore PKCS12 RSA-4096 permanen (`CN=Splicer Release`, SHA-256 `a06afae1715984b8c933c7fb990647815ba249294432fb10f2dbf9b862acd566`), signing `v2` + `v3` aktif via `local.properties` (tidak pernah di-commit/dicetak), plus rule `-keep` untuk `moe.shizuku.api.BinderContainer` & `moe.shizuku.server.**` agar aman dari minifikasi R8.
- **IPC Shizuku & Shizuku-Next (`aidl/moe/shizuku/server/*.aidl`, `moe/shizuku/api/BinderContainer.kt`, `AndroidManifest.xml`, `SplicerShizukuProvider.kt`, `ShizukuShellClient.kt`)**: Memperbaiki permission menjadi `moe.shizuku.manager.permission.API_V23`, membongkar `BinderContainer` Parcelable pada `sendBinder` & `getBinder`, handshake `attachApplication` + `IShizukuApplication` callback (`probeServerIdentity` pasca-izin), penemuan manager tersembunyi via broadcast `rikka.shizuku.intent.action.REQUEST_BINDER`, serta resolusi 4-tier (`ROOT_SU`, `SHIZUKU_ROOT`, `SHIZUKU_SHELL`, `APP_SANDBOX`).
- **Eksekutor & Staging Terpadu (`PrivilegedShell.kt`, `PrivilegeController.kt`, `RuntimeFrameworkManager.kt`, `OnDeviceInjector.kt`, `TargetAppController.kt`)**: Streaming file biner/bundel langsung lewat `stdin` (menghindari blokir SELinux `u:r:shell:s0` terhadap `/data/user/0`), resolusi eksplisit `/debug_ramdisk/su`, timeout pipe terkendali, dan tombol 1-tap `Start Server`, `Inject Live`, serta `Force Stop` melalui `su` maupun `Shizuku` / `Shizuku-Next`.

---

## 2. Verifikasi Terakhir

| Pemeriksaan | Perintah / Target | Status |
| :--- | :--- | :--- |
| **Audit Batas `<= 350` Baris/File** | Script PowerShell audit non-biner | `OVER_350_COUNT: 0` |
| **Audit Warna Compose Hardcoded** | `Select-String -Pattern 'Color\(0x'` di luar `Theme.kt` | `HARDCODED_COLOR_MATCHES: 0` |
| **Unit Test JVM (5 Suite)** | `$env:JAVA_HOME = "C:\OpenJDK23"; .\gradlew.bat testDebugUnitTest assembleRelease --no-daemon` | Lulus **`36/36`** (`SplicerUnitTest`: 14, `SplicerMultiScriptAndFrameworkTest`: 8, `SplicerUrlAndTemplateTest`: 6, `SplicerScriptImportTest`: 5, `SplicerBinaryAndCodecTest`: 3; `0` gagal/error/skip) |
| **Build & Signature APK Release** | `apksigner.bat verify -v --print-certs app\build\outputs\apk\release\app-release.apk` | Lulus (`2,327,035` B; `CN=Splicer Release`, RSA-4096, Scheme `v2=true` & `v3=true`; upgrade `adb install -r` sukses) |
| **Uji Live AVD `Shizuku-Next` (`v14.0.46-next`)** | `emulator-5554` (Android 15 `google_apis` `x86_64`, `Enforcing`) | **UID 2000 (`adb unroot`)**: prompt `Always allow` sukses -> `Shizuku / ADB (UID 2000)` + 1-tap `Force Stop (Shizuku)` pada `com.android.settings` (`PID 23102` -> kosong). **UID 0 (`adb root`)**: auto-upgrade ke `Shizuku Root (UID 0)` -> `Start` meluncurkan `FridaMod` (`PID 22340` root `127.0.0.1:27042`) -> `Inject Live (Shizuku Root)` menjalankan `rt_inject_cli` (`PID 23266` root) -> `Force Stop (Shizuku Root)` & `Stop` bersih; `0` crash |
| **Evaluasi Jalur Root `/debug_ramdisk/su` AVD** | `emulator-5554` (`splicer_api35`) | `/debug_ramdisk` terpasang sebagai bagian rootfs `/dev/block/dm-5` (`ext4 ro`), `/system/xbin/su` menolak `u0_a*`, & Zygote memblokir SUID (`PR_SET_NO_NEW_PRIVS`). Root `UID 0` penuh di AVD standar berjalan melalui `Shizuku-Next` (`adb root`); root biner `su` langsung membutuhkan `ramdisk` ber-Magisk/`rootAVD` |
