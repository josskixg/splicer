# Splicer — Software Design Patterns Catalog (MCP, System, Splice, Hook & UI)

Dokumen ini memetakan **Design Patterns** yang digunakan di seluruh arsitektur **Splicer** (`dev.splicer.josjis`). Setiap pola dipilih untuk menyelesaikan masalah teknis spesifik pada runtime instrumentation Android sekaligus menjaga setiap file tetap ringkas (`<= 350` baris per file sesuai `AGENTS.md`).

---

## 1. Gambaran Interaksi Antar-Pattern

```mermaid
classDiagram
    class MainActivity
    class SplicerViewModel {
        +StateFlow~SplicerUiState~ uiState
        +onAction(SplicerAction)
    }
    class NativeCoreGateway {
        <<interface>>
        +probeStatus() EngineStatus
        +listModules(limit) List~ElfModuleInfo~
        +runSelfSplice() SelfSpliceResult
        +scanAob(pattern) AobScanResult
    }
    class JniNativeCoreGateway
    class HookScriptAnalyzer {
        +analyze(script) ScriptAuditReport
    }
    class HookAuditRule {
        <<interface>>
        +evaluate(context) List~ScriptFinding~
    }
    class McpLoopbackServer {
        +Start(port, apiKey) bool
        +Stop()
    }
    class McpToolRegistry {
        +Register(McpToolCommand)
        +Dispatch(jsonRpc) string
    }
    class SpliceLedger {
        +RecordAcquireAndCut() uint64
        +MarkRestored(id)
    }
    class ScopedPageWritable {
        <<RAII Guard>>
    }

    MainActivity --> SplicerViewModel : observes StateFlow
    SplicerViewModel --> NativeCoreGateway : Gateway Pattern
    JniNativeCoreGateway ..|> NativeCoreGateway : JNI Facade
    SplicerViewModel --> HookScriptAnalyzer : validates scripts
    HookScriptAnalyzer *-- HookAuditRule : Specification / Rule Engine
    McpLoopbackServer --> McpToolRegistry : Gatekeeper -> Command Registry
    McpToolRegistry --> SpliceLedger : queries & triggers
    SpliceLedger ..> ScopedPageWritable : Memento + RAII W^X Guard
```

---

## 2. MCP Subsystem Patterns (`app/src/main/cpp/mcp/`)

### 2.1 Gatekeeper / Middleware Pipeline (`McpLoopbackServer`)
- **Masalah**: Pada JsHook v1.3.1, server MCP terikat ke `0.0.0.0` dan mencampur parsing socket, otentikasi, serta eksekusi tool.
- **Solusi**: `mcp_loopback_server.cpp` menerapkan pipeline berlapis:
  1. **Transport Isolation**: `bind()` dikunci ke `htonl(INADDR_LOOPBACK)` (`127.0.0.1`) dengan batas baca payload `64 KiB` dan timeout `SO_RCVTIMEO` 2 detik.
  2. **Endpoint Guard**: menolak semua method/path selain `POST /mcp` (`404 Not Found`).
  3. **Constant-Time Auth Gatekeeper**: memvalidasi header `X-Api-Key` menggunakan `ConstantTimeEquals()` untuk mencegah timing side-channel (`401 Unauthorized` bila gagal).
  4. **Audit Ring-Buffer**: menyimpan maksimal 40 log transaksi terbaru secara thread-safe.

### 2.2 Command + Registry Pattern (`McpToolCommand` & `McpToolRegistry`)
- **Masalah**: Penambahan tool MCP baru (Frida, IL2CPP, `/dev/splicer` ioctl) akan membuat router JSON-RPC membengkak melewati 350 baris jika ditulis sebagai `if-else` monolitik.
- **Solusi**: `mcp_protocol.cpp` mendefinisikan `McpToolCommand`:
  - Menyimpan metadata skema (`name`, `description`, `input_schema_json`) dan pointer/callable `Execute(params_scope)`.
  - `McpToolRegistry` secara otomatis membangun respons `tools/list` dari daftar command terdaftar dan merutekan `tools/call` berdasarkan nama tool (*Open/Closed Principle*).

```mermaid
sequenceDiagram
    participant C as MCP Client (127.0.0.1)
    participant G as McpLoopbackServer (Gatekeeper)
    participant R as McpToolRegistry (Command Router)
    participant T as Concrete McpToolCommand

    C->>G: POST /mcp + X-Api-Key + JSON-RPC body
    G->>G: Enforce 127.0.0.1 + ConstantTimeEquals(X-Api-Key)
    alt Invalid Key
        G-->>C: HTTP 401 Unauthorized
    else Valid Key
        G->>R: DispatchMcpJsonRpc(body)
        R->>T: Execute(params)
        T-->>R: Result JSON
        R-->>G: JSON-RPC 2.0 Envelope
        G-->>C: HTTP 200 OK
    end
```

---

## 3. System & Execution Backend Patterns (`app/src/main/cpp/system/`)

### 3.1 Capability Probe & Strategy Contract
- **Masalah**: Perangkat Android memiliki tingkat hak akses beragam (Non-root, Root `su` dengan `ptrace` + `memfd`, atau GKI Kernel dengan `/dev/splicer`). Mengasumsikan satu mode menyebabkan crash atau status palsu.
- **Solusi**:
  - `proc_maps.cpp` memisahkan **pure parser** (`ParseProcMapsLine`, `SummarizeModulesFromMaps`) dari **runtime probe** (`ProbeEnvironment`, `ListCurrentProcessModules`).
  - Di lapisan domain (`InjectionMode`), pemilihan strategi injeksi (`PTRACE_MEMFD`, `ZYGOTE_CN_PROC`, `KERNEL_BRIDGE`) dievaluasi terhadap hasil `ProbeEnvironment` sehingga UI dan CLI menghasilkan resep eksekusi yang jujur (`READY` vs `GATED`).

### 3.2 JNI Facade + Kotlin Gateway (`jni_bridge.cpp` & `NativeCoreGateway.kt`)
- **Masalah**: Memanggil fungsi `external` JNI secara langsung dari `ViewModel` membuat logika UI mustahil diuji di JVM host tanpa perangkat Android.
- **Solusi**:
  - `jni_bridge.cpp` menjadi **Facade** tipis tanpa logika bisnis (hanya konversi `jstring` ↔ `std::string`).
  - `NativeCoreGateway` adalah interface Kotlin yang diimplementasikan oleh `JniNativeCoreGateway` di produksi dan dapat diganti dengan `FakeNativeCoreGateway` di unit test JUnit.

---

## 4. Memory & Binary Splicing Patterns (`app/src/main/cpp/splice/`)

### 4.1 RAII W^X Page Guard (`ScopedPageWritable`)
- **Masalah**: Membuka halaman kode menjadi `PROT_READ | PROT_WRITE | PROT_EXEC` (`RWX`) lalu lupa mengembalikannya ke `RX` saat terjadi error meninggalkan celah keamanan dan langsung terdeteksi oleh anti-cheat yang memindai halaman `RWX`.
- **Solusi**: Class RAII `ScopedPageWritable` menghitung batas halaman (`addr & ~(page_size - 1)`), memanggil `mprotect(..., RWX)` saat konstruksi, dan **selalu** memanggil `__builtin___clear_cache` serta mengembalikan `mprotect(..., PROT_READ | PROT_EXEC)` pada `CommitAndRestoreRx()` / destruktor.

### 4.2 Memento + Transaction Ledger (`SpliceRecord` & `SpliceLedger`)
- **Masalah**: Patch inline tanpa pencatatan byte asli tidak dapat di-rollback (`Acquire → Cut → Restore`).
- **Solusi**: `SpliceLedger` bertindak sebagai *Caretaker* thread-safe yang menyimpan objek Memento `SpliceRecord` (`id`, `address`, `original_bytes`, `patched_bytes`, `state`) dengan kapasitas ring-buffer terikat (`<= 128` entri).

---

## 5. Hook Script Analysis & Runtime Patterns (`domain/`)

### 5.1 Specification / Rule Engine (`HookAuditRule` & `HookScriptAnalyzer`)
- **Masalah**: Skrip komunitas Frida/JsHook sering mengalami bug fatal (dua modul menimpa `File.exists.implementation`, `Java.registerClass` dipanggil per request HTTP, `dlopen(NULL)` mengembalikan handle utama).
- **Solusi**: `HookAuditRules.kt` memecah setiap pemeriksaan menjadi implementasi interface `HookAuditRule`. `HookScriptAnalyzer` menjalankan seluruh rule terhadap `ScriptScanContext` dan menghitung skor kelayakan (`0..100`).

### 5.2 Mediator / Unified Hook Bus (Pada Preset & Agent Runtime)
- Alih-alih mengizinkan modul individual menulis ke `.implementation`, seluruh modul mendaftarkan filter ke satu mediator terpusat per method (dicontohkan pada preset `Unified Stealth Cloak Bus` dan `Unified SSL Unpinner`), lengkap dengan caching instance proxy DEX.

---

## 6. UI Architecture Patterns (`ui/`)

### 6.1 Unidirectional Data Flow (UDF / MVI)
- **State**: `SplicerUiState` adalah satu-satunya sumber kebenaran (*Single Source of Truth*) yang bersifat immutable.
- **Intent / Action**: `SplicerAction` (sealed interface) merepresentasikan seluruh interaksi pengguna (`RefreshTelemetry`, `ExecuteSelfSplice`, `RunAobScan`, `SelectTarget`, `SelectPreset`, `ToggleMcpServer`, dll.).
- **Keuntungan**: Composable di `ui/screens/*Screen.kt` sepenuhnya *stateless* (hanya menerima `state` dan `onAction`), bebas kebocoran callback, mudah di-preview, dan setiap file layar berukuran `< 220` baris.
