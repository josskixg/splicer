<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="brand/splicer-lockup-dark.svg" />
    <source media="(prefers-color-scheme: light)" srcset="brand/splicer-lockup-light.svg" />
    <img src="brand/splicer-lockup-dark.svg" alt="Splicer" width="440" />
  </picture>
</p>

<p align="center">
  <strong>Android Runtime Workstation · C++20 ELF64/32 Dissector · Shizuku &amp; Shizuku-Next IPC · Loopback MCP Server</strong>
</p>

<p align="center">
  <a href="https://github.com/josskixg/splicer/actions/workflows/ci.yml"><img src="https://github.com/josskixg/splicer/actions/workflows/ci.yml/badge.svg" alt="Splicer CI" /></a>
  <img src="https://img.shields.io/badge/License-MIT-F0F6FC?style=flat-square" alt="MIT License" />
  <img src="https://img.shields.io/badge/Package-dev.splicer.josjis-2EE59D?style=flat-square" alt="Package" />
  <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.0.21" />
  <img src="https://img.shields.io/badge/Native-C%2B%2B20%20NDK-00599C?style=flat-square&logo=cplusplus&logoColor=white" alt="C++20 NDK" />
  <img src="https://img.shields.io/badge/UI-Compose%20Material%203-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Compose M3" />
  <img src="https://img.shields.io/badge/Android-8.0%E2%80%9315%20(API%2026--35)-3DDC84?style=flat-square&logo=android&logoColor=black" alt="Android 26-35" />
  <img src="https://img.shields.io/badge/MCP-127.0.0.1%3A27182-18181B?style=flat-square" alt="Loopback MCP" />
</p>

---

**Splicer** (`dev.splicer.josjis`) is a native **Kotlin 2.0 + Jetpack Compose Material 3 + C++20 NDK** mobile reverse-engineering and runtime diagnostics workstation for Android `arm64-v8a`, `armeabi-v7a`, and `x86_64`. Built as a standalone APK (no Xposed/Magisk module required), it pairs a native read-only ELF/APK dissector, unified JS sandbox & multi-script bundler, and 4-tier `su` / Shizuku / **Shizuku-Next** execution layer with a strict loopback (`127.0.0.1:27182`) MCP server.

---

## Architecture Overview

```mermaid
flowchart LR
    UI["Compose Material 3 UI<br/>(5-Tab MVI · Dynamic Color · Floating HUD)"] --> Domain["Kotlin Domain Layer<br/>(APK Forensics · JS Rule Audit · Multi-.js Bundler)"]
    Domain --> JNI["C++20 NDK Core (libsplicer.so)<br/>(ELF64 mmap · W^X Splice · XZ Decoder · MCP Server)"]
    Domain --> Priv["4-Tier PrivilegedShell<br/>(Direct su · Shizuku-Next UID 0/2000 · Sandbox)"]
    Client["Local AI / CLI Client"] -->|"POST 127.0.0.1:27182/mcp<br/>X-Api-Key"| JNI
```

---

## 4-Tier Standalone APK Privilege Matrix

| Tier | Detection & Mechanism | Capabilities |
| :--- | :--- | :--- |
| **Root APK (`UID 0`)** | Explicit `su` lookup (`/debug_ramdisk/su`, `/system/{bin,xbin}/su`, `/sbin/su`) | Full `Start Server`, `Inject Live (su)`, `Force Stop (su)`, and SELinux `/data/local/tmp` staging |
| **Shizuku Root (`UID 0`)** | Zero-dependency AIDL + `BinderContainer` + `Shizuku-Next` `REQUEST_BINDER` discovery (`serverUid == 0`) | Works without Magisk module on rooted Shizuku / ADB root: 1-tap `Start Server`, `Inject Live (Shizuku Root)`, `Force Stop` |
| **Shizuku / ADB (`UID 2000`)** | Official `IShizukuService` + `IShizukuApplication` Binder IPC over `moe.shizuku.manager.permission.API_V23` | 1-tap `Force Stop (Shizuku)`, `/data/local/tmp` `stdin`-streamed binary staging, debuggable target workflows |
| **App Sandbox (Non-Root)** | Isolated `WebView` JS sandbox + APK ZIP analyzer + `/proc/self/maps` | Full static APK/ELF dissection, Hook Lab multi-`.js` sandbox, Floating HUD preview, and Loopback MCP |

---

## 5-Tab Workstation

1. **Home & Framework Runtime (`CoreEngineScreen`, `FrameworkManagerPanel`)**
   - Live privilege hero status (`Running`, `Root Ready`, `Shizuku Root Ready`, `Shizuku Ready`, `Gadget Ready`, `Local Sandbox`) with 1-tap `Start` / `Stop` / `Shizuku Access`.
   - 4 runtime slots (**FridaMod**, **FridaServer**, **FridaInject**, **FridaGadget**) featuring an in-app **C++20 `.xz` / `.gz` / `.zip` unpacker**, ELF `PT_INTERP` validation, **Direct URL & GitHub Fork auto-ABI downloader** (`🔗`), SAF local archive import, and custom port/Gadget mode persistence.
   - Quick toggles for **System Floating Window** (`TYPE_APPLICATION_OVERLAY`), **Loopback MCP Server**, 4-step **Quick-Start Guide**, Dark/Light/System theme, Temp/Log wipe, and optional neutral `SysNotes` launcher alias.

2. **Apps Scope (`TargetsScreen`, `TargetForensicsSheet`, `TargetScriptsSection`)**
   - `User Apps | System Apps` tabs with cached icons and instant package search.
   - **Per-APK Multi-`.js` Ordered Bindings**: bind multiple `.js` scripts in deterministic priority order plus global hooks, run all bound scripts together in the sandbox, export merged bundles, or launch 1-tap **`Inject Live`** / **`Force Stop`**.
   - **APK Forensics & Engine Detector**: identifies *Unity IL2CPP / Mono, Unreal Engine 4/5, Flutter (Dart AOT), React Native Hermes, Godot*, checks `global-metadata.dat`, inspects cert SHA-256, lets you tap any `.so` straight into the ELF Dissector, and generates tailored per-engine hook templates via **`New .js for App`**.

3. **Scripts & Hook Lab (`HookLabScreen`, `HookScriptAnalyzer`)**
   - Flat script manager with `+` creation, SAF file/folder import, **`🔗` GitHub/Gist raw URL import**, and 5 read-only diagnostic starter scripts.
   - `Code | Console | Classes` editor with custom **Rule Engine** static audit (`HookAuditRule`, including `ESM_UNBUNDLED_MODULE` checks), dual-mode `runtime/rt_*.js` shims, `WebView` sandbox runner with Floating HUD `moddraw` output, and `.js` bundle exporter.

4. **Tools — C++20 ELF64/32 & Native Workbench (`BinaryLabScreen`)**
   - **ELF Dissector (`mmap`)**: PIE, Full/Partial RELRO, NX Stack, Stack Canary, `DT_NEEDED`, `.dynsym` symbol search with 1-tap hook generator, ASCII strings extractor, file AOB scanner, and 256-byte **Hex/ASCII + Little-Endian Inspector**.
   - **Codec & Engine PoC**: live UTF-8 / Hex / Base64 / CRC32 / MD5 / SHA-256 / Int32 / Float32 LE / XOR converter, RAII `W^X` **Self-Splice PoC** (`ScopedPageWritable` + `SpliceLedger` Memento), `UnifiedHookBus`, and live `/proc/self/maps` module viewer.

5. **Logs & Loopback MCP (`McpSecurityScreen`, `RuntimeLogsPanel`)**
   - `Script Logs`, `System Logs`, and **Loopback MCP** tester (`127.0.0.1:27182`, constant-time `X-Api-Key` verification, 64 KiB request cap) covering **18 JSON-RPC 2.0 tools**.

---

## Repository Structure

```text
splicer/
├── AGENTS.md                  # Engineering governance & 350-line/file hard limit
├── HANDOFF.md                 # Latest verification & release handoff notes
├── brand/                     # SVG lockups, symbols, app icons & brand guidelines
├── docs/
│   ├── CONCEPT.md             # 4-plane architecture & design rationale
│   ├── DESIGN_PATTERNS.md     # MCP Registry, Memento, RAII, Rule Engine, MVI catalog
│   └── POC_GUIDE.md           # Active vs Gated matrix & 18 MCP tool specs
└── app/src/
    ├── main/aidl/moe/shizuku/server/   # Official Shizuku / Shizuku-Next AIDL contracts
    ├── main/cpp/                       # C++20 JNI facade, ELF, Splice, XZ, Agent, MCP
    ├── main/java/dev/splicer/josjis/   # nativebridge, domain, system, overlay, ui
    ├── main/java/moe/shizuku/api/      # BinderContainer wire-format Parcelable
    └── test/java/dev/splicer/josjis/   # JVM unit test suites (36 tests)
```

---

## Build, Signing & Verification

**Prerequisites**: Android SDK (Compile SDK `35`, Build Tools `35.0.0`, NDK `30.0.16248370`, CMake `3.22.1`) and JDK `17+` (verified with OpenJDK 23).

```powershell
# Run all JVM unit tests and assemble APK (debug signing fallback if keystore unset)
$env:JAVA_HOME = 'C:\OpenJDK23'
.\gradlew.bat testDebugUnitTest assembleRelease --no-daemon
```

To sign release builds with your own keystore, place these properties in `local.properties` (both `local.properties` and `keystore/` are gitignored):

```properties
splicer.storeFile=keystore/your-release.jks
splicer.storePassword=<your-store-password>
splicer.keyAlias=<your-key-alias>
splicer.keyPassword=<your-key-password>
```

Verify the APK signature (`apksigner`) and enforce the `<= 350` lines/file invariant:

```powershell
& "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" verify -v --print-certs app\build\outputs\apk\release\app-release.apk
```

---

## Loopback MCP Quickstart

Enable **Loopback MCP Server** in **Home** (or **Logs → MCP**), copy the generated `X-Api-Key`, forward the port over ADB if testing from desktop, and call `tools/list` or any of the 18 tools:

```bash
adb forward tcp:27182 tcp:27182
curl -s -X POST http://127.0.0.1:27182/mcp \
  -H "Content-Type: application/json" \
  -H "X-Api-Key: <your-api-key>" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"splicer_status","arguments":{}}}'
```

---

## Scope & Documentation

- Cross-process runtime injection and daemon launch rely strictly on OS root `su`, **Shizuku**, **Shizuku-Next**, or user-imported Frida/Florida binaries — no kernel module (`.ko`) or built-in anti-detection bypass payloads are bundled inside the APK.
- See [AGENTS.md](AGENTS.md), [HANDOFF.md](HANDOFF.md), [docs/CONCEPT.md](docs/CONCEPT.md), [docs/DESIGN_PATTERNS.md](docs/DESIGN_PATTERNS.md), and [docs/POC_GUIDE.md](docs/POC_GUIDE.md) for architecture details and contributor rules.
