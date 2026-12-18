/**
 * Splicer v0.1.0 — frida_compat.js
 * Dual-mode Frida JS API compatibility layer:
 * - In standard Frida host (`frida -U -f ... -l bundle.js`): preserves real Frida APIs.
 * - In Splicer WebView JS Sandbox: installs Java/Interceptor/Module/Process/Memory/ptr shims
 *   backed by __SPLICER_HOST_CTX__ and routes hooks into Splicer.bus.
 */
(function (root) {
    "use strict";

    const hasNativeFrida = typeof root.Java !== "undefined" &&
        typeof root.Interceptor !== "undefined" &&
        typeof root.Module !== "undefined";

    root.__SPLICER_FRIDA_MODE__ = hasNativeFrida ? "frida" : "splicer_sandbox";
    if (hasNativeFrida) return;

    const hostCtx = root.__SPLICER_HOST_CTX__ || {
        pid: 1000,
        uid: 10000,
        abi: "arm64-v8a",
        pageSize: 4096,
        modules: []
    };

    const memStore = new Map();
    const stringStore = new Map();
    const javaClassCache = new Map();
    const registeredClasses = new Map();
    const exportTable = new Map();
    let nextSyntheticAddr = 0x7000100000n;

    class NativePointer {
        constructor(value) {
            if (value instanceof NativePointer) {
                this._addr = value._addr;
            } else if (typeof value === "bigint") {
                this._addr = BigInt.asUintN(64, value);
            } else if (typeof value === "number") {
                this._addr = BigInt.asUintN(64, BigInt(Math.trunc(value)));
            } else if (typeof value === "string") {
                const s = value.trim();
                this._addr = s ? BigInt.asUintN(64, BigInt(s.startsWith("0x") ? s : Number(s))) : 0n;
            } else {
                this._addr = 0n;
            }
        }
        isNull() { return this._addr === 0n; }
        toInt32() { return Number(BigInt.asIntN(32, this._addr)); }
        toUInt32() { return Number(BigInt.asUintN(32, this._addr)); }
        toString(radix) { return radix === 10 ? this._addr.toString(10) : "0x" + this._addr.toString(16); }
        add(v) { return new NativePointer(this._addr + new NativePointer(v)._addr); }
        sub(v) { return new NativePointer(this._addr - new NativePointer(v)._addr); }
        and(v) { return new NativePointer(this._addr & new NativePointer(v)._addr); }
        or(v) { return new NativePointer(this._addr | new NativePointer(v)._addr); }
        xor(v) { return new NativePointer(this._addr ^ new NativePointer(v)._addr); }
        shl(n) { return new NativePointer(this._addr << BigInt(n)); }
        shr(n) { return new NativePointer(this._addr >> BigInt(n)); }
        equals(v) { return this._addr === new NativePointer(v)._addr; }
        compare(v) {
            const o = new NativePointer(v)._addr;
            return this._addr < o ? -1 : (this._addr > o ? 1 : 0);
        }
        readUtf8String() { return stringStore.get(this._addr.toString()) || ""; }
        readCString() { return this.readUtf8String(); }
        writeUtf8String(str) { stringStore.set(this._addr.toString(), String(str)); return this; }
        readByteArray(len) { return (memStore.get(this._addr.toString()) || []).slice(0, len); }
        readU8() { return (memStore.get(this._addr.toString()) || [0])[0] & 0xff; }
        readU16() {
            const b = memStore.get(this._addr.toString()) || [0, 0];
            return ((b[0] || 0) & 0xff) | (((b[1] || 0) & 0xff) << 8);
        }
        readU32() {
            const b = memStore.get(this._addr.toString()) || [0, 0, 0, 0];
            return (((b[0] || 0) & 0xff) | (((b[1] || 0) & 0xff) << 8) |
                (((b[2] || 0) & 0xff) << 16) | (((b[3] || 0) & 0xff) << 24)) >>> 0;
        }
        readS32() { return this.readU32() | 0; }
        readPointer() { return new NativePointer(this.readU32()); }
        writeU8(v) { memStore.set(this._addr.toString(), [v & 0xff]); return this; }
        writeU32(v) {
            memStore.set(this._addr.toString(), [v & 0xff, (v >> 8) & 0xff, (v >> 16) & 0xff, (v >> 24) & 0xff]);
            return this;
        }
        replace(v) { this._addr = new NativePointer(v)._addr; return this; }
    }

    const ptr = (v) => new NativePointer(v);

    const Memory = {
        alloc(size) {
            const addr = nextSyntheticAddr;
            nextSyntheticAddr += BigInt(Math.max(16, Number(size) || 16));
            memStore.set(addr.toString(), new Array(Math.min(256, Number(size) || 16)).fill(0));
            return ptr(addr);
        },
        allocUtf8String(text) {
            const p = Memory.alloc(String(text).length + 1);
            p.writeUtf8String(String(text));
            return p;
        },
        protect() { return true; },
        copy(dst, src, size) {
            const bytes = ptr(src).readByteArray(size);
            memStore.set(ptr(dst)._addr.toString(), bytes);
        },
        readByteArray: (address, len) => ptr(address).readByteArray(len),
        writeByteArray: (address, bytes) => { memStore.set(ptr(address)._addr.toString(), Array.from(bytes)); },
        scanSync(address, size, pattern) {
            const bytes = ptr(address).readByteArray(size);
            const tokens = String(pattern).trim().split(/\s+/).filter(Boolean);
            if (!tokens.length || bytes.length < tokens.length) return [];
            const matches = [];
            for (let i = 0; i <= bytes.length - tokens.length; i++) {
                let hit = true;
                for (let j = 0; j < tokens.length; j++) {
                    if (tokens[j] === "?" || tokens[j] === "??") continue;
                    if (bytes[i + j] !== parseInt(tokens[j], 16)) { hit = false; break; }
                }
                if (hit) matches.push({ address: ptr(address).add(i), size: tokens.length });
            }
            return matches;
        },
        scan(address, size, pattern, callbacks) {
            for (const m of Memory.scanSync(address, size, pattern)) {
                if (callbacks?.onMatch?.(m.address, m.size) === "stop") break;
            }
            callbacks?.onComplete?.();
        }
    };

    const defaultModules = [
        { name: "libc.so", base: ptr("0x7200000000"), size: 0x120000, path: "/apex/com.android.runtime/lib64/bionic/libc.so" },
        { name: "libdl.so", base: ptr("0x7200200000"), size: 0x20000, path: "/apex/com.android.runtime/lib64/bionic/libdl.so" },
        { name: "libart.so", base: ptr("0x7201000000"), size: 0x600000, path: "/apex/com.android.art/lib64/libart.so" },
        { name: "libsplicer.so", base: ptr("0x7202000000"), size: 0x80000, path: "/data/app/dev.splicer.josjis/lib/arm64/libsplicer.so" },
        { name: "libil2cpp.so", base: ptr("0x7203000000"), size: 0x400000, path: "/data/app/sample/lib/arm64/libil2cpp.so" }
    ];

    const Process = {
        id: Number(hostCtx.pid) || 1000,
        arch: String(hostCtx.abi || "arm64-v8a").includes("64") ? "arm64" : "arm",
        platform: "linux",
        pageSize: Number(hostCtx.pageSize) || 4096,
        pointerSize: String(hostCtx.abi || "arm64-v8a").includes("64") ? 8 : 4,
        isDebuggerAttached: () => false,
        enumerateModules: () => (Array.isArray(hostCtx.modules) && hostCtx.modules.length > 0)
            ? hostCtx.modules.map((m) => ({ name: m.name, base: ptr(m.base || "0x7200000000"), size: m.size || 4096, path: m.path || m.name }))
            : defaultModules.slice(),
        findModuleByName: (name) => Process.enumerateModules().find((m) => m.name === name || m.path.endsWith("/" + name)) || null,
        getModuleByName: (name) => {
            const mod = Process.findModuleByName(name);
            if (!mod) throw new Error("Module not found: " + name);
            return mod;
        }
    };

    const Module = {
        findBaseAddress: (name) => Process.findModuleByName(name)?.base || null,
        getBaseAddress: (name) => Process.getModuleByName(name).base,
        findExportByName(modName, exportName) {
            const key = (modName || "*") + "!" + exportName;
            if (!exportTable.has(key)) {
                const p = nextSyntheticAddr;
                nextSyntheticAddr += 0x100n;
                exportTable.set(key, ptr(p));
            }
            return exportTable.get(key);
        },
        getExportByName: (m, e) => Module.findExportByName(m, e),
        enumerateExports: (modName) => [
            { type: "function", name: "init", address: Module.findExportByName(modName, "init") }
        ],
        enumerateImports: () => [],
        enumerateSymbols: (modName) => Module.enumerateExports(modName)
    };

    const Interceptor = {
        attach(target, callbacks) {
            const sym = "native:" + ptr(target).toString();
            const id = root.Splicer?.bus?.attach(sym, "interceptor_" + sym, callbacks || {}, 100) || 0;
            return { detach: () => root.Splicer?.bus?.detach(id) };
        },
        replace(target, replacement) {
            const sym = "native_replace:" + ptr(target).toString();
            root.Splicer?.bus?.attach(sym, "interceptor_replace", { onEnter: replacement }, 100);
        },
        revert() {},
        detachAll: () => root.Splicer?.bus?.clearAll() || 0,
        flush() {}
    };

    function createMethodProxy(className, methodName) {
        const fn = function () { return undefined; };
        Object.defineProperty(fn, "implementation", {
            get: () => fn,
            set(implFn) {
                root.Splicer?.bus?.attach("java:" + className + "." + methodName, "java_impl", { onEnter: implFn }, 100);
            }
        });
        fn.overload = function () {
            const sig = Array.prototype.slice.call(arguments).join(",");
            return {
                set implementation(implFn) {
                    root.Splicer?.bus?.attach("java:" + className + "." + methodName + "(" + sig + ")", "java_impl", { onEnter: implFn }, 100);
                }
            };
        };
        fn.overloads = [];
        return fn;
    }

    const Java = {
        available: true,
        androidVersion: "15",
        perform(fn) { if (typeof fn === "function") fn(); },
        performNow(fn) { if (typeof fn === "function") fn(); },
        use(className) {
            if (javaClassCache.has(className)) return javaClassCache.get(className);
            const methods = new Map();
            const wrapper = new Proxy({}, {
                get(_t, prop) {
                    if (prop === "$new") return (...args) => ({ __javaClass: className, __args: args });
                    if (prop === "class") return { getName: () => className };
                    const name = String(prop);
                    if (!methods.has(name)) methods.set(name, createMethodProxy(className, name));
                    return methods.get(name);
                }
            });
            javaClassCache.set(className, wrapper);
            return wrapper;
        },
        registerClass(spec) {
            const name = spec?.name || "dev.splicer.proxy.Anonymous";
            const cls = {
                $new: (...args) => Object.assign({ __javaClass: name, __args: args }, spec?.methods || {})
            };
            registeredClasses.set(name, cls);
            return cls;
        },
        choose(_className, callbacks) { callbacks?.onComplete?.(); },
        array: (_type, arr) => Array.from(arr || []),
        cast: (obj) => obj,
        enumerateLoadedClassesSync: () => Array.isArray(hostCtx.loadedClasses) && hostCtx.loadedClasses.length > 0
            ? hostCtx.loadedClasses
            : ["java.io.File", "java.security.MessageDigest", "javax.crypto.Cipher", "javax.net.ssl.SSLContext", "javax.net.ssl.HttpsURLConnection"]
    };

    root.NativePointer = NativePointer;
    root.ptr = ptr;
    root.NULL = ptr(0);
    root.Memory = Memory;
    root.Process = Process;
    root.Module = Module;
    root.Interceptor = Interceptor;
    root.Java = Java;
})(typeof globalThis !== "undefined" ? globalThis : this);
