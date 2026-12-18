# AGENTS.md — Splicer Engineering Governance, Design Patterns & Invariants

File ini adalah kontrak engineering tertinggi di repositori **Splicer** (`dev.splicer.josjis`). Setiap kontributor manusia maupun AI agent wajib mematuhi aturan di bawah ini tanpa pengecualian.

---

## 1. Aturan Ukuran File: Maksimal 350 Baris (Hard Limit)

- **Batas Mutlak**: **Setiap file source code, header, script build, konfigurasi, maupun dokumentasi di repositori ini TIDAK BOLEH melebihi 350 baris fisik (`<= 350 lines`)** — hanya mengecualikan skrip shell bawaan tooling seperti `gradlew`.
- **Target Ideal**: `80–250` baris per file dengan satu tanggung jawab tunggal (*Single Responsibility Principle*).
- **Tindakan Wajib Sebelum Menyimpan File**:
  - Jika sebuah file mendekati `300` baris, **pecah berdasarkan batas Design Pattern** (misalnya pisahkan `Protocol/Registry` dari `Socket Transport`, pisahkan `Rule` dari `Analyzer`, atau pisahkan tiap layar Compose ke `ui/screens/*Screen.kt`).
  - Dilarang memadatkan beberapa baris kode ke satu baris panjang demi mengakali batas 350 baris; keterbacaan tetap utama.
- **Perintah Audit Cepat (PowerShell)**:
  ```powershell
  Get-ChildItem -Recurse -File | Where-Object {
    $_.FullName -notmatch '\\(\.gradle|\.kotlin|build|\.cxx)\\' -and
    $_.Name -ne 'gradlew' -and $_.Extension -notin @('.png','.ico','.jar')
  } | ForEach-Object {
    $n = (Get-Content -Raw $_.FullName).Split("`n").Count
    if ($n -gt 350) { Write-Error "OVER 350 LINES ($n): $($_.FullName)" }
  }
  ```

---

## 2. Identitas & Stack Proyek

- **App Name**: `Splicer`
- **Package (`applicationId`)**: `dev.splicer.josjis`
- **Native Engine / Daemon**: `libsplicer.so` / `splicerd`
- **Kernel Bridge (opsional/GKI)**: `/dev/splicer` (`splicer_kmod.ko`)
- **MCP Endpoint**: `http://127.0.0.1:27182/mcp`
- **Toolchain**:
  - Android UI & Domain: **Kotlin 2.0.21**, **Jetpack Compose Material 3** (BOM `2024.09.02`), `minSdk = 26`, `targetSdk = 35`, JVM `17`.
  - Native Core: **C++20** via Android NDK + CMake (`-std=c++20 -Wall -Wextra -fno-exceptions -fno-rtti`).
  - Build System: **Gradle 8.11** + **AGP 8.7.3**.

---

## 3. Standar Design Pattern Wajib

Detail lengkap dan diagram UML/Mermaid tersedia di `docs/DESIGN_PATTERNS.md`. Ringkasan aturan per lapisan:

1. **MCP Layer (`app/src/main/cpp/mcp/`)**:
   - **Command + Registry Pattern (`McpToolRegistry`)**: setiap tool MCP didaftarkan sebagai command mandiri (`name`, `description`, `schema`, `handler`). Router JSON-RPC tidak boleh berisi blok `if-else` raksasa yang mencampur logika bisnis.
   - **Gatekeeper / Middleware Pipeline (`McpLoopbackServer`)**: pisahkan pembacaan HTTP berbatas (`<= 64 KiB`) → validasi path `POST /mcp` → verifikasi `X-Api-Key` *constant-time* → dispatch ke `McpToolRegistry` → pencatatan audit ring-buffer.
2. **System & Backend Layer (`app/src/main/cpp/system/`)**:
   - **Capability Probe & Strategy Contract**: pisahkan deteksi environment (`ProbeEnvironment`), parser `/proc/<pid>/maps` + verifikasi ELF64 (`proc_maps`), dan backend eksekusi (In-Process vs Root Daemon `ptrace+memfd` vs Kernel `/dev/splicer`).
3. **Splice & Memory Layer (`app/src/main/cpp/splice/`)**:
   - **Memento Pattern (`SpliceRecord` + `SpliceLedger`)**: simpan snapshot `original_bytes` sebelum menyentuh memori target.
   - **RAII Permission Guard (`ScopedPageWritable`)**: buka izin tulis halaman (`mprotect` ter-align ke `page_size`) hanya selama penulisan byte, flush I-Cache (`__builtin___clear_cache`), dan kunci kembali ke `PROT_READ | PROT_EXEC` secara otomatis pada destruktor.
4. **JNI & Domain Boundary (`nativebridge/` & `domain/`)**:
   - **Facade + Gateway Pattern**: `jni_bridge.cpp` bertindak sebagai Facade tipis ke C++20; di sisi Kotlin, `NativeCoreGateway` memisahkan `ViewModel` dari panggilan `external` statis agar mudah diuji di JVM.
   - **Rule Engine / Specification Pattern (`HookAuditRule` + `HookScriptAnalyzer`)**: setiap detektor bug skrip adalah objek aturan independen yang dievaluasi oleh `HookScriptAnalyzer`.
   - **Mediator / Unified Hook Bus**: seluruh hook pada method yang sama wajib melalui satu dispatcher berantai (anti-overwrite).
5. **UI Layer (`app/src/main/java/dev/splicer/josjis/ui/`)**:
   - **Unidirectional Data Flow / MVI (`SplicerUiState` + `SplicerAction`)**: seluruh layar menerima state immutable dan mengirim event melalui satu kontrak `onAction: (SplicerAction) -> Unit`.
   - **Feature-Sliced Screens**: setiap tab berada di file `ui/screens/*Screen.kt` terpisah, memakai komponen atomik dari `ui/components/SplicerWidgets.kt`.

---

## 4. Invarian Keamanan & Kejujuran Ground-Truth

1. **Loopback-Only MCP**: `McpLoopbackServer` wajib bind eksklusif ke `127.0.0.1` (`INADDR_LOOPBACK`) — dilarang keras menggunakan `0.0.0.0` tanpa mTLS.
2. **Package & Binary Stealth**: dilarang memakai kata `hook`, `frida`, `xposed`, `cheat`, atau `mod` pada `applicationId`, komponen Manifest, nama `.so`, atau socket.
3. **Zero Fake Offsets / Zero Silent Stubs**: jangan pernah mengarang offset, nomor `ioctl`, atau membuat hook no-op yang diklaim aktif. Tandai fitur lintas-proses yang membutuhkan root/kernel sebagai `GATED` bila perangkat belum memenuhi prasyarat.
4. **Disiplin Build & Git**: jangan menjalankan perintah `git` maupun menjalankan proses build kecuali sesuai instruksi operator pada sesi aktif.

---

## 5. Peta Struktur Modular

```text
splicer/
├── AGENTS.md                           # Kontrak engineering & batas 350 baris/file
├── README.md                           # Ikhtisar proyek & quickstart
├── brand/                              # Master SVG (100/100 audit), konsep, & panduan visual
├── docs/
│   ├── CONCEPT.md                      # Arsitektur 4-plane & komparasi vs JsHook v1.3.1
│   ├── DESIGN_PATTERNS.md              # Katalog design pattern MCP, System, Splice, Hook, UI
│   └── POC_GUIDE.md                    # Spesifikasi PoC, JSON-RPC MCP, & panduan uji
└── app/src/
    ├── main/cpp/
    │   ├── CMakeLists.txt
    │   ├── jni_bridge.cpp              # JNI Facade
    │   ├── common/hex_json.{hpp,cpp}   # Pure hex, JSON escape, constant-time compare
    │   ├── system/proc_maps.{hpp,cpp}  # /proc/maps parser, ELF64 verifier, env probe
    │   ├── splice/aob_scanner.{hpp,cpp}# Wildcard IDA AOB compiler & scanner
    │   ├── splice/splice_engine.{hpp,cpp} # ScopedPageWritable RAII + Memento Ledger
    │   └── mcp/
    │       ├── mcp_protocol.{hpp,cpp}  # Command + Registry JSON-RPC 2.0 router
    │       └── mcp_loopback_server.{hpp,cpp} # Loopback HTTP Gatekeeper & thread lifecycle
    ├── main/java/dev/splicer/josjis/
    │   ├── MainActivity.kt
    │   ├── nativebridge/               # SplicerNative + NativeCoreGateway (Bridge/Gateway)
    │   ├── domain/                     # Models, MiniJson, HookAuditRule Engine, Presets
    │   └── ui/
    │       ├── SplicerAction.kt        # MVI Action sealed hierarchy
    │       ├── SplicerUiState.kt       # Immutable UI state snapshot
    │       ├── SplicerViewModel.kt     # UDF state coordinator
    │       ├── SplicerApp.kt           # App shell & navigation
    │       ├── components/             # Atomic reusable Compose widgets
    │       ├── screens/                # CoreEngine, Targets, HookLab, McpSecurity screens
    │       └── theme/Theme.kt
    └── test/java/dev/splicer/josjis/       # Unit tests (Rule Engine, MiniJson, UDF Gateway)
```
