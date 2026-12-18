#pragma once

#include <cstdint>
#include <mutex>
#include <string>
#include <vector>

namespace splicer {

struct OverlayPrimitive {
    std::string kind;   // "rect", "line", "circle", "text", "crosshair"
    float x = 0.0f;
    float y = 0.0f;
    float x2 = 0.0f;
    float y2 = 0.0f;
    float radius = 0.0f;
    std::string color_hex = "#00E5FF";
    std::string label;
};

/**
 * Thread-safe bounded double-buffer for HUD / moddraw diagnostic frames.
 * Decouples producers (MCP / scripts / native telemetry) from the Compose/Overlay canvas.
 */
class OverlayFrameQueue {
public:
    static OverlayFrameQueue& Instance();

    static constexpr size_t kMaxPrimitivesPerFrame = 128;

    uint64_t SubmitFrame(std::vector<OverlayPrimitive> primitives);
    void Clear();
    std::string SerializeCurrentFrameJson() const;

private:
    OverlayFrameQueue() = default;
    mutable std::mutex mu_;
    uint64_t frame_seq_ = 0;
    std::vector<OverlayPrimitive> current_;
};

} // namespace splicer
