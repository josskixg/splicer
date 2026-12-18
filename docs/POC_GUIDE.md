# Splicer v0.1.0 — Technical & Verification Guide

Dokumen ini merangkum seluruh subsistem aktif di **v0.1.0**, daftar lengkap **18 tool MCP**, serta komponen opsional yang berstatus **Gated**.

---

## 1. Matriks Subsistem (Active vs Gated)

| Subsistem & Pattern | Lokasi Kode | Status | Cara Kerja Aktual |
| :--- | :--- | :--- | :--- |
| **System Probe & `/proc/self/maps`** | `cpp/system/proc_maps.cpp` | **Aktif** | Mem-parsing VMA, memeriksa `\x7FELF`, dan mendeteksi `su` (`/debug_ramdisk/su`, `/system/{bin,xbin}/su`, `/sbin/su`) maupun `/dev/splicer`. |
| **Shizuku & Shizuku-Next IPC (4-Tier)** | `system/{SplicerShizukuProvider,ShizukuShellClient,PrivilegedShell,PrivilegeController}.kt` | **Aktif** | AIDL + `BinderContainer` zero-dependency, penemuan manager hidden via `REQUEST_BINDER`, `ROOT_SU` / `SHIZUKU_ROOT` (`UID 0`) / `SHIZUKU_SHELL` (`UID 2000`), serta staging `/data/local/tmp` via `stdin`. |
| **Framework Runtime & C++20 `.xz` Decoder** | `system/{RuntimeFrameworkManager,OnDeviceInjector,FrameworkDownloadClient}.kt`, `cpp/system/xz_*.cpp` | **Aktif** | Pengelola 4 slot (`FridaMod`, `FridaServer`, `FridaInject`, `FridaGadget`), dekoder `.xz`/`.gz`/`.zip`, verifikasi ELF `PT_INTERP`, serta unduhan URL/GitHub fork. |
| **C++20 ELF64/32 Dissector & Hex** | `cpp/elf/{elf_header,elf_scanner,hex_inspector}.cpp` | **Aktif** | Memetakan file `.so` secara read-only (`mmap`) untuk header, PIE/RELRO/NX/Canary, `.dynsym`, strings, file AOB, dan hex/little-endian inspector. |
| **APK & Engine Forensics** | `domain/{ApkForensicsAnalyzer,EngineHookTemplateGenerator}.kt` | **Aktif** | Membaca APK/Split-APK via `ZipFile` untuk mendeteksi Unity IL2CPP/Mono, Unreal, Flutter, Hermes, Godot, header `global-metadata.dat`, dan generator template per-engine. |
| **Codec & Hash Workbench** | `domain/CodecWorkbench.kt` | **Aktif** | Konversi real-time UTF-8, Hex, Base64, CRC32, MD5, SHA-256, Int32/Float32 LE, dan XOR. |
| **RAII W^X + Memento Self-Splice** | `cpp/splice/splice_engine.cpp` | **Aktif (In-Process)** | `ScopedPageWritable` + `SpliceLedger` mem-patch halaman kode (`42 -> 99 -> 42`) dan memulihkan byte asli. |
| **Unified Hook Bus & Observer Daemon** | `cpp/agent/hook_bus.cpp`, `cpp/daemon/*.cpp` | **Aktif** | Dispatcher rantai in-process + protokol daemon observasi `@splicer_ctrl_v1`. |
| **Loopback MCP Server (18 Tools)** | `cpp/mcp/{mcp_protocol,mcp_tools_extended,mcp_tools_elf}.cpp` | **Aktif** | Bind ketat `127.0.0.1:27182`, validasi `X-Api-Key` *constant-time*, routing JSON-RPC 2.0. |
| **JS Sandbox, Rule Audit & Floating HUD** | `domain/{JsSandboxRunner,HookScriptAnalyzer}.kt`, `overlay/SplicerOverlayService.kt` | **Aktif** | `WebView` sandbox (`assets/runtime/rt_*.js`), audit statis termasuk deteksi `ESM_UNBUNDLED_MODULE`, bundler multi-`.js`, dan HUD `TYPE_APPLICATION_OVERLAY`. |
| **Kernel Driver `splicer_kmod.ko`** | `/dev/splicer` (`docs/CONCEPT.md`) | **Gated** | Tidak dibundel dalam APK standar; modul kernel GKI opsional berada di luar distribusi APK. |

---

## 2. Daftar 18 Tool MCP (`POST http://127.0.0.1:27182/mcp`)

1. `splicer_status` — ABI, PID, page size, jumlah ELF, status `su`/`/dev/splicer`, dan ledger.
2. `splicer_list_maps` — modul ELF unik dari `/proc/self/maps`.
3. `splicer_aob_scan` — scan pola byte IDA wildcard pada arena memori.
4. `splicer_self_splice` — eksekusi siklus `Acquire -> Cut -> Restore` (`42 -> 99 -> 42`).
5. `splicer_splice_ledger` — riwayat Memento `SpliceLedger`.
6. `splicer_analyze_elf` — header ELF64/32, PIE/RELRO/NX/Canary, `DT_NEEDED`, & hitungan simbol.
7. `splicer_elf_symbols` — filter simbol `.dynsym`/`.symtab` (`path`, `filter`) beserta RVA.
8. `splicer_elf_strings` — ekstraksi string ASCII (`path`, `filter`) beserta offset hex.
9. `splicer_hex_dump` — dump 256 byte hex/ASCII + nilai little-endian (`path`, `offsetHex`).
10. `splicer_hook_bus_state` — node aktif di `UnifiedHookBus`.
11. `splicer_hook_bus_attach` — mendaftarkan handler (`target`, `module`) pada `UnifiedHookBus`.
12. `splicer_hook_bus_clear` — melepas seluruh handler aktif.
13. `splicer_daemon_status` — status `splicerd` melalui `@splicer_ctrl_v1`.
14. `splicer_list_processes` — enumerasi proses berjalan.
15. `splicer_daemon_watch` — mendaftarkan `package` ke watcher `CN_PROC`.
16. `splicer_daemon_log` — membaca log ring-buffer `splicerd`.
17. `splicer_overlay_frame` — mengirim primitif HUD ke `OverlayFrameQueue`.
18. `splicer_overlay_clear` — mengosongkan antrean primitif HUD.
