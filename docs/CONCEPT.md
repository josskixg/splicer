# Splicer — Technical Concept & 4-Plane Architecture Blueprint

Dokumen ini merumuskan arsitektur penuh **Splicer (`dev.splicer.josjis`)**: framework instrumentasi runtime Android, binary splicing, dan reverse engineering terintegrasi AI (MCP) yang dirancang untuk melampaui kemampuan **JsHook v1.3.1** dengan fondasi **Kotlin 2.0 + Jetpack Compose + C++20 NDK**.

---

## 1. Evaluasi Kritis JsHook v1.3.1 & Titik Lompatan Splicer

Dari hasil bedah biner `jshook-v1.3.1.apk` (`me.jsonet.jshook`), terdapat empat pelajaran arsitektural utama:

1. **Apa yang sudah bagus di JsHook v1.3.1**:
   - Meninggalkan ketergantungan Xposed manifest dan beralih ke **root daemon + Zygote fork monitor (`CN_PROC` / kernel `kprobe` + Netlink)**.
   - Menggunakan **`ptrace` + `PTRACE_O_SUSPEND_SECCOMP` + `memfd`** untuk menyuntikkan payload `.so` tanpa meninggalkan path file mencolok di disk.
   - Merender overlay **ImGui out-of-process** melalui Surface daemon dan menyediakan **MCP server** bawaan untuk kendali agent AI.
2. **Kelemahan fatal JsHook v1.3.1 yang diselesaikan Splicer**:
   - **Risiko Keamanan MCP `0.0.0.0`**: `jshook-mcp-server` melakukan bind HTTP plaintext ke `0.0.0.0:<port>`. Di jaringan Wi-Fi bersama, endpoint yang sanggup mengeksekusi Frida dan menulis memori kernel terbuka ke seluruh LAN. **Splicer mengunci MCP secara ketat ke `127.0.0.1` (`INADDR_LOOPBACK`)** untuk diteruskan lewat `adb forward` atau tunnel terenkripsi, dengan perbandingan `X-Api-Key` *constant-time*.
   - **Tabrakan Hook & Kebocoran DEX di Lapisan Skrip**: ekosistem skrip JsHook menulis langsung `Class.method.implementation = ...` sehingga modul root, anti-Frida, dan anti-debugger saling menimpa (`File.exists`, `BufferedReader.readLine`), serta sering memanggil `Java.registerClass` berulang per koneksi. **Splicer menyediakan Unified Hook Bus + Static `HookScriptAnalyzer`** yang mendeteksi tabrakan dan kebocoran sebelum skrip dijalankan.
   - **Siklus Hidup Tanpa Teardown (`Acquire` tanpa `Restore`)**: skrip yang di-unload meninggalkan patch/trampoline menggantung di proses target. **Splicer menerapkan ledger `Acquire → Cut → Restore`** baik di native C++20 maupun di lapisan dispatcher skrip.
   - **Closed-Source & Footprint Nama**: package `me.jsonet.jshook` memuat kata `hook` dan URL update-nya mati (`404`). **Splicer menggunakan identitas netral `dev.splicer.josjis`** dengan kode sumber Kotlin + C++20 yang modular dan terdokumentasi penuh.

---

## 1.5 Kontrak Adopsi Penuh: 100% Fitur JsHook + Superset Splicer

**Prinsip Cakupan**: Splicer **mengambil seluruh fitur JsHook v1.3.1 tanpa ada yang dikurangi (100% feature parity)**, lalu memperkuat setiap lapisannya dengan keamanan, lifecycle `Acquire → Cut → Restore`, dan fondasi Kotlin + C++20:

| Domain Fitur JsHook v1.3.1 | Apa yang Ada di JsHook | Adopsi & Upgrade di Splicer (`Superset`) |
| :--- | :--- | :--- |
| **Dual-Layer Hook Engine** | Java/ART (`java.js` bridge) + Native (`FridaMod` / Gum `Interceptor`) | Diambil penuh + ditambah **Unified Hook Bus** (chained per-method dispatcher, bebas saling timpa) & **Memento `SpliceLedger`**. |
| **23+ Global JS Runtime API (`jscore`)** | `app`, `base64`, `json`, `crypto`, `device`, `file`, `storage`, `thread`, `keys`, `convert`, `kernel`, `memory`, `dex`, `dialog`, `http`, `modmenu`, `media`, `moddraw`, `canvas`, `view`, `runtime`, `colors`, `toast`/`alert`/`confirm` | Diadopsi seluruhnya dengan namespace kompatibel + perbaikan bug (seperti typo `colors.READ` → `colors.RED`, lifecycle auto-cleanup, serta tipe typed Kotlin/TS definitions untuk autocomplete). |
| **DEX Bytecode Search** | Bundling **DexKit** (`org.luckypray.*`) di `mod.dex` untuk pencarian signature cepat | Diadopsi penuh untuk pencarian class/method terobfuskasi R8 secara real-time di dalam proses target. |
| **Game & Binary Bridges** | Built-in `il2cpp_bridge.js` (Unity IL2CPP) + `r2_agent.js` (`globalThis.r2` / r2frida) | Diadopsi penuh + ditambah **post-`il2cpp_init` deferred resolver**, **C++20 IDA Wildcard AOB Scanner**, dan helper W2S/struct reader. |
| **Out-of-Process UI & ESP** | `JsHookImguiModMenuService` + **Dear ImGui / ImPlot / EGL / Vulkan** overlay di proses daemon + `modmenu`/`moddraw`/`canvas` | Diambil penuh (rendering di Surface daemon di luar hierarchy View target + penanganan `block_untrusted_touches`) dengan sinkronisasi state dua arah ke Compose UI. |
| **Stealth Native Injector** | Root daemon + `ptrace` + `PTRACE_O_SUSPEND_SECCOMP` + `SIGSYS` suppression + `memfd` `dlopen` | Diambil penuh di daemon `splicerd` + validasi ELF64 & RAII `ScopedPageWritable` agar tidak meninggalkan halaman `RWX`. |
| **Dual Spawn Watcher** | Kernel `kprobe` (`wake_up_new_task` + Netlink) dengan fallback userspace Linux `CN_PROC` (`zygote64`/`zygote32`) | Diambil penuh sehingga tetap bisa menginjeksi sebelum `Application.onCreate()` baik dengan maupun tanpa modul kernel. |
| **Multi-Kernel `.ko` Driver** | Modul `.ko` untuk kernel `4.19`, `5.4`, `5.10`, `5.15`, `6.1`, `6.6` (`/dev/jshook` ioctl R/W memori + module base) | Diambil penuh sebagai `splicer_kmod.ko` (`/dev/splicer`) dengan penguncian PID daemon, batas ukuran transfer, dan fail-safe simbol `kallsyms` anti-reboot. |
| **Built-in Editor & Script Store** | Editor JS Ace (`completer.js`), Markdown viewer, manajemen repo skrip online/offline & deep-link | Diambil penuh menggunakan editor kode native cepat di Compose + integrasi **`HookScriptAnalyzer`** statis sebelum skrip dijalankan + deep-link `splicer://`. |
| **Built-in MCP AI Server** | `jshook-mcp-server` (`frida_list_targets`, `frida_execute`, `frida_unload`, `frida_read_log`, `frida_save_script`, `kernel_status`, `kernel_get_module_base`, `kernel_read_*`, `kernel_write_*`) | Seluruh tool `frida_*` dan `kernel_*` diambil penuh + ditambah `splicer_*` (`aob_scan`, `self_splice`, `splice_ledger`, `list_maps`), diamankan dengan bind **`127.0.0.1`** + constant-time `X-Api-Key` + `McpToolRegistry`. |

---

## 2. Arsitektur 4-Plane Splicer

```mermaid
flowchart TD
    subgraph Host["Workstation / AI Agent"]
        IDE["CLI / IDE / Antigravity MCP Client"]
    end

    subgraph Plane1["Plane 1 — Workstation App (Kotlin + Jetpack Compose)"]
        UI["Compose Material 3 UI (Dashboard, Targets, Hook Lab, MCP)"]
        ANA["HookScriptAnalyzer & Unified Script Compiler"]
        JNI["SplicerNative JNI Bridge"]
    end

    subgraph Plane2["Plane 2 — Native Core & Root Daemon (C++20: libsplicer.so / splicerd)"]
        MCP["Loopback MCP Server (127.0.0.1:27182, Constant-Time API Key)"]
        INJ["Stealth Injector (ptrace + PTRACE_O_SUSPEND_SECCOMP + memfd)"]
        MON["Process Spawn Monitor (Netlink / CN_PROC Zygote Watcher)"]
        OVL["Out-of-Process Overlay Compositor (SurfaceControl / EGL / Vulkan)"]
    end

    subgraph Plane3["Plane 3 — In-Target Splice Runtime"]
        CORE["Splicer Core (ELF64 Parser, /proc/maps, Wildcard AOB, Acquire-Cut-Restore)"]
        BUS["Unified Hook Bus (Chained Java/ART + Native Trampoline Dispatch)"]
        BRG["Domain Bridges (Crypto Tap, SSL Unifier, Unity IL2CPP Resolver)"]
    end

    subgraph Plane4["Plane 4 — Optional GKI Kernel Bridge (/dev/splicer)"]
        KMOD["splicer_kmod.ko (wake_up_new_task kprobe + Netlink + PID-locked ioctl R/W)"]
    end

    IDE <-->|"adb forward tcp:27182"| MCP
    UI --> ANA --> JNI
    JNI <--> CORE
    JNI <--> MCP
    MCP <--> INJ
    MON --> INJ --> BUS
    BUS --> CORE
    BUS --> BRG
    KMOD <-->|"Netlink + /dev/splicer ioctl"| MON
    OVL -.->|"Separate Daemon Surface"| UI
```

---

## 3. Siklus Hidup Hook & Patch (`Acquire → Cut → Restore`)

Setiap modifikasi instruksi di Splicer wajib mengikuti mesin status deterministik berikut agar tidak meninggalkan halaman `RWX` terbuka atau instruksi korup saat proses masih berjalan:

```mermaid
stateDiagram-v2
    [*] --> Unbound
    Unbound --> Acquired: Verify /proc/maps + ELF bounds + Snapshot original_bytes
    Acquired --> Cut: Page-align mprotect(RWX) + Write trampoline/patch + Flush I-Cache + mprotect(RX)
    Cut --> Acquired: Restore original_bytes + Flush I-Cache + mprotect(RX)
    Acquired --> Unbound: Release slot from SpliceLedger
    Cut --> RollbackFailed: Target unmapped / permission fault (logged, never silent)
```

### Kontrak Injeksi Daemon (`splicerd`, Target Full Mode)

```mermaid
sequenceDiagram
    participant Z as Zygote64 / Kernel Kprobe
    participant D as splicerd (Root Daemon)
    participant T as Target Process
    participant M as Loopback MCP / UI

    Z->>D: Fork event (pid, uid, package cmdline)
    D->>D: Match against armed target rule
    D->>T: ptrace(PTRACE_SEIZE) + PTRACE_O_SUSPEND_SECCOMP
    D->>T: Create anonymous memfd + dlopen_ext(libsplicer_agent.so)
    D->>T: Invoke splicer_agent_entry(config_fd, script_fd) + install SIGSYS guard
    T-->>D: Handshake ACK + Unified Hook Bus ready
    D->>T: ptrace(PTRACE_DETACH)
    T-->>M: Stream telemetry & splice ledger over abstract/Unix socket
```

---

## 4. Desain Unified Hook Bus (Solusi Anti-Konflik Skrip)

Pada framework lama, dua fitur bypass yang menyentuh API Java yang sama akan saling menghancurkan:
- Anti-Root memasang `File.exists.implementation = fnA`
- Anti-Frida memasang `File.exists.implementation = fnB` → **`fnA` hilang**.

Di **Splicer**, runtime menerapkan **Per-Method Interceptor Chain**:
1. Saat sebuah method Java/ART pertama kali diminta oleh modul mana pun (`ssl`, `root`, `frida`, `crypto`), Splicer memasang **satu** native/ART dispatcher pada method tersebut.
2. Setiap modul mendaftarkan handler berprioritas `(moduleId, priority, onEnter, onLeave)` dengan kemampuan *short-circuit* (`ctx.overrideReturn(false)`).
3. Menyalakan atau mematikan sebuah modul dari UI/MCP hanya mengubah flag aktif atau melepas node handler dari rantai dispatcher **tanpa perlu memasang ulang hook atau mendaftarkan ulang `Java.registerClass`**.

---

## 5. Kontrak Kernel Bridge (`/dev/splicer`, Gated Extension)

Untuk target dengan anti-cheat/anti-tamper agresif yang memblokir `ptrace` atau memantau `/proc/<pid>/mem`, Plane 4 mendefinisikan modul kernel GKI opsional (`splicer_kmod.ko`) dengan disiplin ketat:
- **Otorisasi Ketat**: device node `/dev/splicer` memiliki mode `0600` (`root:root`) dan melakukan penguncian sesi tunggal terhadap `tgid` milik `splicerd` + verifikasi `CAP_SYS_ADMIN`.
- **Operasi Minimal**:
  - `SPLICER_IOC_BIND_DAEMON`: mengikat PID daemon dan port Netlink penerima event fork.
  - `SPLICER_IOC_QUERY_MODBASE`: mencari base address VMA modul ELF pada `mm_struct` target secara read-only (`mmap_read_lock`).
  - `SPLICER_IOC_COPY_MEM`: membaca/menulis memori virtual target melalui `access_process_vm` dengan batas ukuran per transaksi (`<= 64 KiB`) dan validasi pointer userland (`copy_from_user` / `copy_to_user`).
- **Fail-Safe Boot**: menyediakan parameter modul `disable_kprobe=1` dan verifikasi simbol `kallsyms` sebelum registrasi agar tidak memicu kernel panic pada kernel vendor non-standar.

---

## 6. Peta Jalan Pengembangan (Roadmap)

| Fase | Cakupan Deliverables | Status |
| :--- | :--- | :--- |
| **Phase 1 — Foundation & In-Process PoC (`v0.1.0`)** | Brand kit, `AGENTS.md`, `DESIGN_PATTERNS.md`, Kotlin Compose Material 3 UI, C++20 `libsplicer.so` (`/proc/self/maps`, ELF64 verifier, IDA AOB scanner, RAII+Memento `Acquire → Cut → Restore` self-splice, loopback MCP JSON-RPC server `127.0.0.1:27182`), Rule-Engine `HookScriptAnalyzer` + unit tests | **Source Complete (Build Ditunda Sesuai Instruksi)** |
| **Phase 2 — Root Daemon, Dual Spawn Watcher & Stealth Injector (`v0.2.0`)** | Binary `splicerd` via `libsu`, monitor `CN_PROC` Zygote64/32, `ptrace` + `PTRACE_O_SUSPEND_SECCOMP` + `SIGSYS` guard + `memfd` loader, full MCP `frida_*` control tools | Planned (100% JsHook Daemon Parity) |
| **Phase 3 — Full `jscore` Runtime, Bridges & ImGui/Vulkan Overlay (`v0.3.0`)** | QuickJS/Frida Gum + Unified Hook Bus, 23+ API global `jscore` (`modmenu`, `moddraw`, `canvas`, `dex`/DexKit, `memory`, `crypto`, `storage`, `http`, `view`, dll.), `il2cpp_bridge`, `r2` agent, out-of-process Dear ImGui/EGL/Vulkan overlay & Script Store | Planned (100% JsHook Runtime & UI Parity) |
| **Phase 4 — Multi-Version GKI Kernel Bridge (`v0.4.0`)** | Modul `splicer_kmod.ko` (`4.19`, `5.4`, `5.10`, `5.15`, `6.1`, `6.6`) dengan `wake_up_new_task` kprobe + Netlink fork stream + `/dev/splicer` ioctl (`kernel_read_*`, `kernel_write_*`, `module_base`) | Planned (100% JsHook Kernel Parity) |
