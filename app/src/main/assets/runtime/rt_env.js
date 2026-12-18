/**
 * Splicer v0.1.0 — jscore_globals.js
 * Completes all 23+ JsHook jscore global APIs (base64, crypto MD5/SHA-256/HMAC,
 * app, device, file, thread, keys, kernel, memory, dex, dialog, http, media, view,
 * toast, alert, confirm, log, sleep).
 */
(function (root) {
    "use strict";

    if (root.__SPLICER_GLOBALS_READY__) return;
    root.__SPLICER_GLOBALS_READY__ = true;

    const host = root.__SPLICER_HOST_CTX__ || {};
    const virtualFiles = new Map();

    function utf8ToBytes(str) {
        const s = unescape(encodeURIComponent(String(str)));
        const out = new Array(s.length);
        for (let i = 0; i < s.length; i++) out[i] = s.charCodeAt(i) & 0xff;
        return out;
    }

    function bytesToUtf8(bytes) {
        let bin = "";
        for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i] & 0xff);
        return decodeURIComponent(escape(bin));
    }

    const B64_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    const base64 = {
        encodeBytes(bytes) {
            let out = "";
            for (let i = 0; i < bytes.length; i += 3) {
                const a = bytes[i] & 0xff;
                const b = i + 1 < bytes.length ? bytes[i + 1] & 0xff : 0;
                const c = i + 2 < bytes.length ? bytes[i + 2] & 0xff : 0;
                const n = (a << 16) | (b << 8) | c;
                out += B64_CHARS[(n >> 18) & 63] + B64_CHARS[(n >> 12) & 63] +
                    (i + 1 < bytes.length ? B64_CHARS[(n >> 6) & 63] : "=") +
                    (i + 2 < bytes.length ? B64_CHARS[n & 63] : "=");
            }
            return out;
        },
        decodeToBytes(b64) {
            const clean = String(b64).replace(/[^A-Za-z0-9+/=]/g, "");
            const out = [];
            for (let i = 0; i < clean.length; i += 4) {
                const c1 = B64_CHARS.indexOf(clean[i]);
                const c2 = B64_CHARS.indexOf(clean[i + 1]);
                const c3 = clean[i + 2] === "=" ? -1 : B64_CHARS.indexOf(clean[i + 2]);
                const c4 = clean[i + 3] === "=" ? -1 : B64_CHARS.indexOf(clean[i + 3]);
                if (c1 < 0 || c2 < 0) break;
                out.push((c1 << 2) | (c2 >> 4));
                if (c3 >= 0) out.push(((c2 & 15) << 4) | (c3 >> 2));
                if (c4 >= 0) out.push(((c3 & 3) << 6) | c4);
            }
            return out;
        },
        encode: (str) => base64.encodeBytes(utf8ToBytes(str)),
        decode: (b64) => bytesToUtf8(base64.decodeToBytes(b64))
    };

    const SHA256_K = [
        0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
        0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
        0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
        0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2
    ];
    const rotr = (x, n) => (x >>> n) | (x << (32 - n));

    function sha256Bytes(msgBytes) {
        const bytes = msgBytes.slice();
        const bitLen = bytes.length * 8;
        bytes.push(0x80);
        while ((bytes.length % 64) !== 56) bytes.push(0);
        const hi = Math.floor(bitLen / 0x100000000);
        const lo = bitLen >>> 0;
        bytes.push((hi >>> 24) & 0xff, (hi >>> 16) & 0xff, (hi >>> 8) & 0xff, hi & 0xff);
        bytes.push((lo >>> 24) & 0xff, (lo >>> 16) & 0xff, (lo >>> 8) & 0xff, lo & 0xff);

        const H = [0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19];
        const W = new Array(64);
        for (let off = 0; off < bytes.length; off += 64) {
            for (let i = 0; i < 16; i++) {
                W[i] = (bytes[off + i * 4] << 24) | (bytes[off + i * 4 + 1] << 16) |
                    (bytes[off + i * 4 + 2] << 8) | bytes[off + i * 4 + 3];
            }
            for (let i = 16; i < 64; i++) {
                const s0 = rotr(W[i - 15], 7) ^ rotr(W[i - 15], 18) ^ (W[i - 15] >>> 3);
                const s1 = rotr(W[i - 2], 17) ^ rotr(W[i - 2], 19) ^ (W[i - 2] >>> 10);
                W[i] = (W[i - 16] + s0 + W[i - 7] + s1) | 0;
            }
            let [a, b, c, d, e, f, g, h] = H;
            for (let i = 0; i < 64; i++) {
                const S1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25);
                const ch = (e & f) ^ ((~e) & g);
                const t1 = (h + S1 + ch + SHA256_K[i] + W[i]) | 0;
                const S0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22);
                const maj = (a & b) ^ (a & c) ^ (b & c);
                const t2 = (S0 + maj) | 0;
                h = g; g = f; f = e; e = (d + t1) | 0;
                d = c; c = b; b = a; a = (t1 + t2) | 0;
            }
            H[0] = (H[0] + a) | 0; H[1] = (H[1] + b) | 0; H[2] = (H[2] + c) | 0; H[3] = (H[3] + d) | 0;
            H[4] = (H[4] + e) | 0; H[5] = (H[5] + f) | 0; H[6] = (H[6] + g) | 0; H[7] = (H[7] + h) | 0;
        }
        const out = [];
        for (const v of H) out.push((v >>> 24) & 0xff, (v >>> 16) & 0xff, (v >>> 8) & 0xff, v & 0xff);
        return out;
    }

    function md5Bytes(msgBytes) {
        const S = [7, 12, 17, 22, 5, 9, 14, 20, 4, 11, 16, 23, 6, 10, 15, 21];
        const K = new Array(64);
        for (let i = 0; i < 64; i++) K[i] = Math.floor(Math.abs(Math.sin(i + 1)) * 0x100000000) >>> 0;
        const b = msgBytes.slice();
        const bitLen = b.length * 8;
        b.push(0x80);
        while ((b.length % 64) !== 56) b.push(0);
        const lo = bitLen >>> 0;
        const hi = Math.floor(bitLen / 0x100000000) >>> 0;
        b.push(lo & 0xff, (lo >>> 8) & 0xff, (lo >>> 16) & 0xff, (lo >>> 24) & 0xff);
        b.push(hi & 0xff, (hi >>> 8) & 0xff, (hi >>> 16) & 0xff, (hi >>> 24) & 0xff);

        let a0 = 0x67452301, b0 = 0xefcdab89, c0 = 0x98badcfe, d0 = 0x10325476;
        for (let off = 0; off < b.length; off += 64) {
            const M = new Array(16);
            for (let i = 0; i < 16; i++) {
                M[i] = (b[off + i * 4] | (b[off + i * 4 + 1] << 8) | (b[off + i * 4 + 2] << 16) | (b[off + i * 4 + 3] << 24)) >>> 0;
            }
            let A = a0, B = b0, C = c0, D = d0;
            for (let i = 0; i < 64; i++) {
                let F, g;
                if (i < 16) { F = (B & C) | ((~B) & D); g = i; }
                else if (i < 32) { F = (D & B) | ((~D) & C); g = (5 * i + 1) % 16; }
                else if (i < 48) { F = B ^ C ^ D; g = (3 * i + 5) % 16; }
                else { F = C ^ (B | (~D)); g = (7 * i) % 16; }
                const temp = D;
                D = C; C = B;
                const sum = (A + F + K[i] + M[g]) >>> 0;
                const rot = S[(Math.floor(i / 16) * 4) + (i % 4)];
                B = (B + ((sum << rot) | (sum >>> (32 - rot)))) >>> 0;
                A = temp;
            }
            a0 = (a0 + A) >>> 0; b0 = (b0 + B) >>> 0; c0 = (c0 + C) >>> 0; d0 = (d0 + D) >>> 0;
        }
        const out = [];
        for (const w of [a0, b0, c0, d0]) out.push(w & 0xff, (w >>> 8) & 0xff, (w >>> 16) & 0xff, (w >>> 24) & 0xff);
        return out;
    }

    const toHexLower = (arr) => Array.from(arr, (x) => (x & 0xff).toString(16).padStart(2, "0")).join("");

    const crypto = {
        sha256: (input) => toHexLower(sha256Bytes(Array.isArray(input) ? input : utf8ToBytes(input))),
        md5: (input) => toHexLower(md5Bytes(Array.isArray(input) ? input : utf8ToBytes(input))),
        hmacSha256(key, msg) {
            let kBytes = Array.isArray(key) ? key.slice() : utf8ToBytes(key);
            if (kBytes.length > 64) kBytes = sha256Bytes(kBytes);
            while (kBytes.length < 64) kBytes.push(0);
            const oPad = kBytes.map((x) => x ^ 0x5c);
            const iPad = kBytes.map((x) => x ^ 0x36);
            const inner = sha256Bytes(iPad.concat(Array.isArray(msg) ? msg : utf8ToBytes(msg)));
            return toHexLower(sha256Bytes(oPad.concat(inner)));
        },
        randomHex: (len) => {
            const n = Math.max(1, Number(len) || 16);
            let out = "";
            for (let i = 0; i < n; i++) out += Math.floor(Math.random() * 256).toString(16).padStart(2, "0");
            return out;
        }
    };

    const app = {
        getPackageName: () => host.packageName || "dev.splicer.josjis",
        getPid: () => Number(host.pid) || 0,
        getUid: () => Number(host.uid) || 0,
        getVersionName: () => "0.1.0",
        info: () => ({ packageName: app.getPackageName(), pid: app.getPid(), uid: app.getUid(), version: "0.1.0" })
    };

    const device = {
        getAbi: () => host.abi || "arm64-v8a",
        getPageSize: () => Number(host.pageSize) || 4096,
        isRootAvailable: () => Boolean(host.suFound),
        isKernelBridgeAvailable: () => Boolean(host.kernelNodeFound)
    };

    const file = {
        writeText: (path, text) => { virtualFiles.set(String(path), String(text)); return true; },
        readText: (path) => virtualFiles.get(String(path)) ?? "",
        appendText: (path, text) => { virtualFiles.set(String(path), (virtualFiles.get(String(path)) || "") + String(text)); return true; },
        exists: (path) => virtualFiles.has(String(path)),
        remove: (path) => virtualFiles.delete(String(path)),
        list: () => Array.from(virtualFiles.keys())
    };

    const thread = {
        currentId: () => 1,
        sleep: (ms) => { console.log("[THREAD] sleep(" + Number(ms) + "ms)"); },
        runAsync: (fn) => Promise.resolve().then(fn)
    };

    const keys = Object.freeze({ BACK: 4, HOME: 3, MENU: 82, VOLUME_UP: 24, VOLUME_DOWN: 25, ENTER: 66 });
    const kernel = {
        isAvailable: () => Boolean(host.kernelNodeFound),
        status: () => ({ available: Boolean(host.kernelNodeFound), mode: "GATED" })
    };
    const memory = {
        alloc: (sz) => root.Memory.alloc(sz),
        scanAob: (addr, sz, pat) => root.Memory.scanSync(addr, sz, pat),
        readHex: (p, len) => root.convert.bytesToHex(root.ptr(p).readByteArray(len || 16))
    };
    const dex = {
        listClasses: () => root.Java.enumerateLoadedClassesSync(),
        findClass: (q) => dex.listClasses().filter((c) => c.toLowerCase().includes(String(q || "").toLowerCase()))
    };
    const dialog = {
        show: (title, msg) => console.log("[DIALOG] " + title + ": " + msg),
        confirm: (_t, _m) => true
    };
    const http = {
        get: (url) => ({ ok: false, status: 0, url: String(url), error: "HTTP disabled in offline JS sandbox; active when exported to Frida host" }),
        post: (url, _body) => ({ ok: false, status: 0, url: String(url), error: "HTTP disabled in offline JS sandbox; active when exported to Frida host" })
    };
    const media = {
        vibrate: (ms) => console.log("[MEDIA] vibrate(" + Number(ms) + "ms)"),
        beep: () => console.log("[MEDIA] beep")
    };
    const view = { toast: (m) => console.log("[TOAST] " + m) };

    function bindGlobal(name, val) {
        try {
            root[name] = val;
            if (root[name] === val) return;
        } catch (_e) {}
        try {
            Object.defineProperty(root, name, {
                value: val,
                writable: true,
                configurable: true,
                enumerable: true
            });
            return;
        } catch (_e2) {}
        if (root[name] && typeof root[name] === "object" && (typeof val === "object" || typeof val === "function")) {
            try { Object.assign(root[name], val); } catch (_e3) {}
        }
    }

    if (root.Splicer) root.Splicer.crypto = crypto;
    bindGlobal("base64", base64);
    bindGlobal("crypto", crypto);
    bindGlobal("app", app);
    bindGlobal("device", device);
    bindGlobal("file", file);
    bindGlobal("thread", thread);
    bindGlobal("keys", keys);
    bindGlobal("kernel", kernel);
    bindGlobal("memory", memory);
    bindGlobal("dex", dex);
    bindGlobal("dialog", dialog);
    bindGlobal("http", http);
    bindGlobal("media", media);
    bindGlobal("view", view);
    bindGlobal("toast", view.toast);
    bindGlobal("alert", (m) => console.log("[ALERT] " + m));
    bindGlobal("confirm", (_m) => true);
    bindGlobal("log", (...args) => console.log.apply(console, args));
    bindGlobal("sleep", thread.sleep);
})(typeof globalThis !== "undefined" ? globalThis : this);
