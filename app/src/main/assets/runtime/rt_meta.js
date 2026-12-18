/**
 * Splicer v0.1.0 — il2cpp_bridge.js
 * Unity IL2CPP diagnostic descriptor registry & World-To-Screen projection helpers.
 */
(function (root) {
    "use strict";

    const state = {
        initialized: false,
        moduleName: "libil2cpp.so",
        assemblies: new Map()
    };

    /**
     * Projects a 3D world coordinate using a 4x4 View-Projection matrix.
     * Unity screen convention: bottom-left origin, Y-inverted for top-left HUD canvas.
     * Set `rowMajor = true` for row-major matrices; defaults to column-major (Unity Matrix4x4).
     */
    function worldToScreen4x4(m, worldPos, viewport, rowMajor) {
        if (!Array.isArray(m) || m.length < 16) return null;
        const x = Number(worldPos.x);
        const y = Number(worldPos.y);
        const z = Number(worldPos.z);
        if (!Number.isFinite(x) || !Number.isFinite(y) || !Number.isFinite(z)) return null;

        let cx, cy, cw;
        if (rowMajor) {
            cx = m[0] * x + m[1] * y + m[2] * z + m[3];
            cy = m[4] * x + m[5] * y + m[6] * z + m[7];
            cw = m[12] * x + m[13] * y + m[14] * z + m[15];
        } else {
            cx = m[0] * x + m[4] * y + m[8] * z + m[12];
            cy = m[1] * x + m[5] * y + m[9] * z + m[13];
            cw = m[3] * x + m[7] * y + m[11] * z + m[15];
        }
        if (!Number.isFinite(cw) || cw <= 0.001) return null;

        const ndcX = cx / cw;
        const ndcY = cy / cw;
        return {
            x: (viewport.width * 0.5) * (1.0 + ndcX),
            y: (viewport.height * 0.5) * (1.0 - ndcY),
            depth: cw
        };
    }

    const Il2CppBridge = {
        status() {
            return {
                initialized: state.initialized,
                moduleName: state.moduleName,
                registeredAssemblies: state.assemblies.size
            };
        },
        registerMetadataSnapshot(assemblyName, classes) {
            state.assemblies.set(String(assemblyName), Array.isArray(classes) ? classes : []);
            state.initialized = true;
        },
        findClass(assemblyName, className) {
            const list = state.assemblies.get(String(assemblyName)) || [];
            return list.find((c) => c.name === className) || null;
        },
        worldToScreen4x4
    };

    root.Il2CppBridge = Il2CppBridge;
})(typeof globalThis !== "undefined" ? globalThis : this);
