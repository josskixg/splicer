/**
 * Splicer v0.1.0 — jscore_bootstrap.js
 * Unified Hook Bus + core JsHook graphics/storage/conversion runtime.
 */
(function (root) {
    "use strict";

    if (root.__SPLICER_JSCORE_READY__) return;
    root.__SPLICER_JSCORE_READY__ = true;

    let nextNodeId = 1;
    const chains = new Map();
    const proxyCache = new Map();
    const cleanups = [];
    const kvStore = new Map();
    const drawBuffer = [];
    const menuItems = [];

    const bus = {
        attach(target, moduleId, handler, priority) {
            const p = typeof priority === "number" ? priority : 100;
            if (!chains.has(target)) chains.set(target, []);
            const list = chains.get(target);
            const existing = list.find((n) => n.moduleId === moduleId && !n.detached);
            if (existing) {
                existing.handler = handler;
                existing.priority = p;
                existing.enabled = true;
                list.sort((a, b) => a.priority - b.priority);
                return existing.id;
            }
            const node = {
                id: nextNodeId++,
                target,
                moduleId,
                priority: p,
                enabled: true,
                detached: false,
                handler
            };
            list.push(node);
            list.sort((a, b) => a.priority - b.priority);
            return node.id;
        },

        dispatch(target, args, originalFn) {
            const list = (chains.get(target) || []).filter((n) => n.enabled && !n.detached);
            const ctx = {
                target,
                args: Array.isArray(args) ? args : [],
                overridden: false,
                returnValue: undefined,
                overrideReturn(val) {
                    this.overridden = true;
                    this.returnValue = val;
                }
            };
            for (const node of list) {
                if (typeof node.handler?.onEnter === "function") node.handler.onEnter(ctx);
                if (ctx.overridden) break;
            }
            if (!ctx.overridden && typeof originalFn === "function") {
                ctx.returnValue = originalFn.apply(null, ctx.args);
            }
            for (let i = list.length - 1; i >= 0; i--) {
                if (typeof list[i].handler?.onLeave === "function") list[i].handler.onLeave(ctx);
            }
            return ctx.returnValue;
        },

        bindJavaMethod(className, methodName, overloadSig) {
            const key = className + "." + methodName;
            if (root.__SPLICER_FRIDA_MODE__ !== "frida" || typeof root.Java === "undefined") {
                return false;
            }
            const cls = root.Java.use(className);
            const targetMethod = Array.isArray(overloadSig) && overloadSig.length > 0
                ? cls[methodName].overload.apply(cls[methodName], overloadSig)
                : cls[methodName];
            if (targetMethod.__splicerBound) return true;
            targetMethod.__splicerBound = true;
            targetMethod.implementation = function () {
                const self = this;
                const callArgs = Array.prototype.slice.call(arguments);
                return bus.dispatch(key, callArgs, function () {
                    return targetMethod.apply(self, callArgs);
                });
            };
            return true;
        },

        detach(id) {
            for (const list of chains.values()) {
                const hit = list.find((n) => n.id === id);
                if (hit) {
                    hit.enabled = false;
                    hit.detached = true;
                    return true;
                }
            }
            return false;
        },

        clearAll() {
            let count = 0;
            for (const list of chains.values()) {
                for (const node of list) {
                    if (!node.detached) {
                        node.enabled = false;
                        node.detached = true;
                        count++;
                    }
                }
            }
            chains.clear();
            while (cleanups.length > 0) {
                const fn = cleanups.pop();
                try { fn(); } catch (_) { /* keep teardown deterministic */ }
            }
            return count;
        },

        snapshot() {
            const out = [];
            for (const list of chains.values()) {
                for (const n of list) {
                    out.push({ id: n.id, target: n.target, module: n.moduleId, priority: n.priority, enabled: n.enabled });
                }
            }
            return out;
        }
    };

    const proxy = {
        getOrCreate(key, factoryFn) {
            if (!proxyCache.has(key)) proxyCache.set(key, factoryFn());
            return proxyCache.get(key);
        }
    };

    const colors = Object.freeze({
        RED: "#FF3B5C",
        READ: "#FF3B5C",
        GREEN: "#00E676",
        CYAN: "#00E5FF",
        AMBER: "#FFB020",
        WHITE: "#F1F5F9",
        BLACK: "#0B0E14",
        argb(a, r, g, b) {
            const hex = (n) => Math.max(0, Math.min(255, n | 0)).toString(16).padStart(2, "0");
            return "#" + hex(a) + hex(r) + hex(g) + hex(b);
        }
    });

    const json = {
        encode: (v) => JSON.stringify(v),
        decode: (s) => JSON.parse(s),
        pretty: (v) => JSON.stringify(v, null, 2)
    };

    const convert = {
        bytesToHex(bytes) {
            return Array.from(bytes, (b) => (b & 0xff).toString(16).padStart(2, "0")).join(" ").toUpperCase();
        },
        hexToBytes(hex) {
            const clean = String(hex).replace(/[^0-9a-fA-F]/g, "");
            const out = [];
            for (let i = 0; i + 1 < clean.length; i += 2) out.push(parseInt(clean.slice(i, i + 2), 16));
            return out;
        },
        strToBytes: (s) => Array.from(unescape(encodeURIComponent(String(s))), (c) => c.charCodeAt(0)),
        bytesToStr: (arr) => decodeURIComponent(escape(String.fromCharCode.apply(null, arr))),
        intToHex: (n) => "0x" + (Number(n) >>> 0).toString(16),
        hexToInt: (h) => parseInt(String(h), 16)
    };

    const storage = {
        set: (k, v) => kvStore.set(String(k), v),
        get: (k, defVal) => (kvStore.has(String(k)) ? kvStore.get(String(k)) : defVal),
        remove: (k) => kvStore.delete(String(k)),
        clear: () => kvStore.clear(),
        keys: () => Array.from(kvStore.keys())
    };

    const moddraw = {
        clear: () => { drawBuffer.length = 0; },
        rect: (x, y, x2, y2, color) => drawBuffer.push({ kind: "rect", x, y, x2, y2, color: color || colors.CYAN }),
        line: (x, y, x2, y2, color) => drawBuffer.push({ kind: "line", x, y, x2, y2, color: color || colors.CYAN }),
        circle: (x, y, radius, color) => drawBuffer.push({ kind: "circle", x, y, radius, color: color || colors.AMBER }),
        crosshair: (x, y, radius, color) => drawBuffer.push({ kind: "crosshair", x, y, radius: radius || 14, color: color || colors.AMBER }),
        text: (x, y, label, color) => drawBuffer.push({ kind: "text", x, y, label: String(label), color: color || colors.WHITE }),
        drawRect: (x, y, x2, y2, color) => moddraw.rect(x, y, x2, y2, color),
        drawLine: (x, y, x2, y2, color) => moddraw.line(x, y, x2, y2, color),
        drawCircle: (x, y, r, color) => moddraw.circle(x, y, r, color),
        drawText: (x, y, label, color) => moddraw.text(x, y, label, color),
        flush: () => drawBuffer.slice()
    };

    const modmenu = {
        addToggle: (id, label, initial, onChange) => menuItems.push({ type: "toggle", id, label, value: Boolean(initial), onChange }),
        addSlider: (id, label, min, max, initial, onChange) => menuItems.push({ type: "slider", id, label, min, max, value: initial, onChange }),
        addButton: (id, label, onClick) => menuItems.push({ type: "button", id, label, onClick }),
        addInput: (id, label, initial, onChange) => menuItems.push({ type: "input", id, label, value: String(initial || ""), onChange }),
        items: () => menuItems.slice(),
        clear: () => { menuItems.length = 0; }
    };

    const runtime = {
        version: "0.1.0",
        packageId: "dev.splicer.josjis",
        get mode() { return root.__SPLICER_FRIDA_MODE__ || "splicer_sandbox"; },
        onCleanup: (fn) => { if (typeof fn === "function") cleanups.push(fn); }
    };

    root.Splicer = { bus, proxy, runtime, moddraw, modmenu, host: root.__SPLICER_HOST_CTX__ || {} };
    root.colors = colors;
    root.json = json;
    root.convert = convert;
    root.storage = storage;
    root.moddraw = moddraw;
    root.modmenu = modmenu;
    root.canvas = moddraw;
    root.runtime = runtime;
})(typeof globalThis !== "undefined" ? globalThis : this);
