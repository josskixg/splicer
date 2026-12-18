#include "overlay/overlay_protocol.hpp"

#include <cmath>
#include <sstream>

#include "common/hex_json.hpp"

namespace splicer {

namespace {

float SanitizeCoord(float v) {
    if (!std::isfinite(v)) return 0.0f;
    if (v < -8192.0f) return -8192.0f;
    if (v > 8192.0f) return 8192.0f;
    return v;
}

} // namespace

OverlayFrameQueue& OverlayFrameQueue::Instance() {
    static OverlayFrameQueue q;
    return q;
}

uint64_t OverlayFrameQueue::SubmitFrame(std::vector<OverlayPrimitive> primitives) {
    if (primitives.size() > kMaxPrimitivesPerFrame) {
        primitives.resize(kMaxPrimitivesPerFrame);
    }
    for (auto& p : primitives) {
        p.x = SanitizeCoord(p.x);
        p.y = SanitizeCoord(p.y);
        p.x2 = SanitizeCoord(p.x2);
        p.y2 = SanitizeCoord(p.y2);
        p.radius = std::max(0.0f, SanitizeCoord(p.radius));
        if (p.color_hex.empty()) p.color_hex = "#00E5FF";
    }
    std::lock_guard<std::mutex> lock(mu_);
    current_ = std::move(primitives);
    return ++frame_seq_;
}

void OverlayFrameQueue::Clear() {
    std::lock_guard<std::mutex> lock(mu_);
    current_.clear();
    ++frame_seq_;
}

std::string OverlayFrameQueue::SerializeCurrentFrameJson() const {
    std::lock_guard<std::mutex> lock(mu_);
    std::ostringstream oss;
    oss << "{\"frameSeq\":" << frame_seq_ << ",\"primitives\":[";
    for (size_t i = 0; i < current_.size(); ++i) {
        const auto& p = current_[i];
        if (i > 0) oss << ',';
        oss << "{"
            << "\"kind\":\"" << JsonEscape(p.kind) << "\","
            << "\"x\":" << p.x << ','
            << "\"y\":" << p.y << ','
            << "\"x2\":" << p.x2 << ','
            << "\"y2\":" << p.y2 << ','
            << "\"radius\":" << p.radius << ','
            << "\"color\":\"" << JsonEscape(p.color_hex) << "\","
            << "\"label\":\"" << JsonEscape(p.label) << "\""
            << "}";
    }
    oss << "]}";
    return oss.str();
}

} // namespace splicer
