#include <jni.h>
#include <string>
#include <vector>

#include "agent/hook_bus.hpp"
#include "common/hex_json.hpp"
#include "common/xz_unpack.hpp"
#include "daemon/ipc_protocol.hpp"
#include "elf/elf_analyzer.hpp"
#include "elf/hex_inspector.hpp"
#include "mcp/mcp_loopback_server.hpp"
#include "mcp/mcp_protocol.hpp"
#include "overlay/overlay_protocol.hpp"
#include "splice/aob_scanner.hpp"
#include "splice/splice_engine.hpp"
#include "system/proc_maps.hpp"

namespace {

jstring ToJString(JNIEnv* env, const std::string& s) {
    return env->NewStringUTF(s.c_str());
}

std::string FromJString(JNIEnv* env, jstring js) {
    if (!js) return {};
    const char* utf = env->GetStringUTFChars(js, nullptr);
    if (!utf) return {};
    std::string out(utf);
    env->ReleaseStringUTFChars(js, utf);
    return out;
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_getEngineStatusJson(
    JNIEnv* env,
    jobject /*thiz*/) {
    return ToJString(env, splicer::SerializeEnvironmentStatusJson());
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_listProcessMapsJson(
    JNIEnv* env,
    jobject /*thiz*/,
    jint max_entries) {
    const size_t limit = (max_entries > 0) ? static_cast<size_t>(max_entries) : 32U;
    return ToJString(env, splicer::SerializeProcessModulesJson(limit));
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_runSelfSplicePocJson(
    JNIEnv* env,
    jobject /*thiz*/) {
    return ToJString(env, splicer::SerializeSelfSpliceReportJson(splicer::ExecuteSelfSplicePoC()));
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_runAobBenchmarkJson(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring custom_pattern) {
    return ToJString(env, splicer::RunAobBenchmarkJson(FromJString(env, custom_pattern)));
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_getSpliceLedgerJson(
    JNIEnv* env,
    jobject /*thiz*/) {
    return ToJString(env, splicer::SerializeSpliceLedgerJson());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_startMcpServer(
    JNIEnv* env,
    jobject /*thiz*/,
    jint port,
    jstring api_key) {
    const uint16_t p = (port > 0 && port <= 65535) ? static_cast<uint16_t>(port) : 27182U;
    return splicer::McpLoopbackServer::Instance().Start(p, FromJString(env, api_key))
               ? JNI_TRUE
               : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_stopMcpServer(
    JNIEnv* /*env*/,
    jobject /*thiz*/) {
    splicer::McpLoopbackServer::Instance().Stop();
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_getMcpServerStateJson(
    JNIEnv* env,
    jobject /*thiz*/) {
    return ToJString(env, splicer::McpLoopbackServer::Instance().GetStateJson());
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_dispatchLocalMcpRpc(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring request_body) {
    return ToJString(env, splicer::DispatchMcpJsonRpc(FromJString(env, request_body)));
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_getHookBusStateJson(
    JNIEnv* env,
    jobject /*thiz*/) {
    return ToJString(env, splicer::UnifiedHookBus::Instance().SerializeJson());
}

extern "C" JNIEXPORT jlong JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_attachHookBusNode(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring target_symbol,
    jstring module_id,
    jint priority) {
    return static_cast<jlong>(splicer::UnifiedHookBus::Instance().Attach(
        FromJString(env, target_symbol),
        FromJString(env, module_id),
        static_cast<int>(priority)));
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_clearHookBus(
    JNIEnv* /*env*/,
    jobject /*thiz*/) {
    return static_cast<jint>(splicer::UnifiedHookBus::Instance().ClearAll());
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_sendDaemonIpcJson(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring request_json) {
    auto res = splicer::daemon::SendIpcRequest(
        splicer::daemon::kControlSocketName,
        FromJString(env, request_json),
        1200);
    if (res.ok) return ToJString(env, res.response);
    return ToJString(
        env,
        "{\"ok\":false,\"daemonRunning\":false,\"error\":\"" +
            splicer::JsonEscape(res.error) + "\"}");
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_getOverlayFrameJson(
    JNIEnv* env,
    jobject /*thiz*/) {
    return ToJString(env, splicer::OverlayFrameQueue::Instance().SerializeCurrentFrameJson());
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_submitOverlaySampleJson(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring label,
    jstring color_hex) {
    std::string lbl = FromJString(env, label);
    std::string col = FromJString(env, color_hex);
    if (lbl.empty()) lbl = "Splicer Diagnostic HUD";
    if (col.empty()) col = "#5B96C9";
    std::vector<splicer::OverlayPrimitive> frame;
    frame.push_back({"rect", 60.0f, 220.0f, 590.0f, 860.0f, 0.0f, col, lbl});
    frame.push_back({"circle", 500.0f, 540.0f, 0.0f, 0.0f, 185.0f, "#4CA674", ""});
    frame.push_back({"crosshair", 500.0f, 540.0f, 0.0f, 0.0f, 45.0f, "#C9934B", "center"});
    frame.push_back({"line", 500.0f, 540.0f, 760.0f, 250.0f, 0.0f, "#C9934B", ""});
    frame.push_back({"text", 640.0f, 214.0f, 0.0f, 0.0f, 0.0f, "#4CA674", "hook: active"});
    splicer::OverlayFrameQueue::Instance().SubmitFrame(std::move(frame));
    return ToJString(env, splicer::OverlayFrameQueue::Instance().SerializeCurrentFrameJson());
}

extern "C" JNIEXPORT void JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_clearOverlayFrame(
    JNIEnv* /*env*/,
    jobject /*thiz*/) {
    splicer::OverlayFrameQueue::Instance().Clear();
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_analyzeElfFileJson(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring path) {
    return ToJString(env, splicer::AnalyzeElfFileJson(FromJString(env, path)));
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_listElfSymbolsJson(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring path,
    jstring filter) {
    return ToJString(env, splicer::ListElfSymbolsJson(FromJString(env, path), FromJString(env, filter), 80));
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_extractElfStringsJson(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring path,
    jstring filter) {
    return ToJString(env, splicer::ExtractElfStringsJson(FromJString(env, path), FromJString(env, filter), 5, 80));
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_scanElfAobJson(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring path,
    jstring pattern) {
    return ToJString(env, splicer::ScanElfAobJson(FromJString(env, path), FromJString(env, pattern), 32));
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_dumpFileHexJson(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring path,
    jstring offset_hex) {
    const uint64_t off = splicer::ParseHexOrDecimalOffset(FromJString(env, offset_hex));
    return ToJString(env, splicer::DumpFileHexJson(FromJString(env, path), off, 256));
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_splicer_josjis_nativebridge_SplicerNative_nativeUnpackXzJson(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring src_path,
    jstring dst_path) {
    const auto res = splicer::xz::UnpackXzFile(FromJString(env, src_path), FromJString(env, dst_path));
    std::string json = "{\"ok\":";
    json += (res.ok ? "true" : "false");
    json += ",\"bytesOut\":";
    json += std::to_string(res.bytes_out);
    json += ",\"error\":\"";
    json += splicer::JsonEscape(res.error);
    json += "\"}";
    return ToJString(env, json);
}
