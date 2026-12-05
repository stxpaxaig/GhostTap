#include <jni.h>
#include <cstdint>
#include <vector>
#include <string>

extern "C" {
void* esp32sim_net_new(double slice_ns);
void esp32sim_net_delete(void* net);
uint32_t esp32sim_net_add(void* net, const uint8_t* mac, uint32_t flash_mb,
                          double start_ns, double x, double y,
                          const uint8_t* board, size_t board_len);
uint32_t esp32sim_net_load(void* net, uint32_t node, uint32_t kind,
                           const uint8_t* data, size_t len);
uint32_t esp32sim_net_boot(void* net);
void esp32sim_net_run(void* net, double until_ns);
double esp32sim_net_now_ns(void* net);
uint32_t esp32sim_net_gpio_set_input(void* net, uint32_t node, uint32_t pin, uint32_t level);
double esp32sim_net_stat(void* net, uint32_t node, uint32_t which);
size_t esp32sim_net_console_take(void* net, uint32_t node);
const uint8_t* esp32sim_net_console_ptr(void* net);
}

extern "C" JNIEXPORT jlong JNICALL
Java_dev_virtualesp32_C6SimulationRuntime_nativeCreate(JNIEnv*, jclass, jdouble sliceNs) {
    return reinterpret_cast<jlong>(esp32sim_net_new(sliceNs));
}
extern "C" JNIEXPORT void JNICALL
Java_dev_virtualesp32_C6SimulationRuntime_nativeDelete(JNIEnv*, jclass, jlong handle) {
    esp32sim_net_delete(reinterpret_cast<void*>(handle));
}
extern "C" JNIEXPORT jint JNICALL
Java_dev_virtualesp32_C6SimulationRuntime_nativeAddNode(JNIEnv* env, jclass, jlong handle,
        jbyteArray mac, jint flashMb, jdouble startNs, jdouble x, jdouble y, jstring board) {
    if (!handle || !mac || env->GetArrayLength(mac) != 6 || !board) return -1;
    jbyte m[6]; env->GetByteArrayRegion(mac, 0, 6, m);
    const char* b = env->GetStringUTFChars(board, nullptr);
    if (!b) return -1;
    uint32_t result = esp32sim_net_add(reinterpret_cast<void*>(handle),
        reinterpret_cast<const uint8_t*>(m), static_cast<uint32_t>(flashMb),
        startNs, x, y, reinterpret_cast<const uint8_t*>(b), std::char_traits<char>::length(b));
    env->ReleaseStringUTFChars(board, b);
    return result == UINT32_MAX ? -1 : static_cast<jint>(result);
}
extern "C" JNIEXPORT jint JNICALL
Java_dev_virtualesp32_C6SimulationRuntime_nativeLoad(JNIEnv* env, jclass, jlong handle,
        jint node, jint kind, jbyteArray bytes) {
    if (!handle || !bytes || node < 0 || kind < 0) return 1;
    const jsize len = env->GetArrayLength(bytes);
    std::vector<uint8_t> data(static_cast<size_t>(len));
    if (len) env->GetByteArrayRegion(bytes, 0, len, reinterpret_cast<jbyte*>(data.data()));
    return static_cast<jint>(esp32sim_net_load(reinterpret_cast<void*>(handle),
        static_cast<uint32_t>(node), static_cast<uint32_t>(kind), data.data(), data.size()));
}
extern "C" JNIEXPORT jint JNICALL
Java_dev_virtualesp32_C6SimulationRuntime_nativeBoot(JNIEnv*, jclass, jlong handle) {
    return handle ? static_cast<jint>(esp32sim_net_boot(reinterpret_cast<void*>(handle))) : 1;
}
extern "C" JNIEXPORT void JNICALL
Java_dev_virtualesp32_C6SimulationRuntime_nativeRun(JNIEnv*, jclass, jlong handle, jdouble untilNs) {
    if (handle) esp32sim_net_run(reinterpret_cast<void*>(handle), untilNs);
}
extern "C" JNIEXPORT jdouble JNICALL
Java_dev_virtualesp32_C6SimulationRuntime_nativeStat(JNIEnv*, jclass, jlong handle, jint node, jint which) {
    if (!handle || node < 0 || which < 0) return 0.0;
    return esp32sim_net_stat(reinterpret_cast<void*>(handle), static_cast<uint32_t>(node), static_cast<uint32_t>(which));
}
extern "C" JNIEXPORT jbyteArray JNICALL
Java_dev_virtualesp32_C6SimulationRuntime_nativeTakeConsole(JNIEnv* env, jclass, jlong handle, jint node) {
    if (!handle || node < 0) return env->NewByteArray(0);
    size_t len = esp32sim_net_console_take(reinterpret_cast<void*>(handle), static_cast<uint32_t>(node));
    const uint8_t* ptr = esp32sim_net_console_ptr(reinterpret_cast<void*>(handle));
    if (len > static_cast<size_t>(INT32_MAX)) return env->NewByteArray(0);
    jbyteArray out = env->NewByteArray(static_cast<jsize>(len));
    if (len && out) env->SetByteArrayRegion(out, 0, static_cast<jsize>(len), reinterpret_cast<const jbyte*>(ptr));
    return out;
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_virtualesp32_C6SimulationRuntime_nativeGpioSetInput(JNIEnv*, jclass, jlong handle,
        jint node, jint pin, jboolean high) {
    if (!handle || node < 0 || pin < 0) return 1;
    return static_cast<jint>(esp32sim_net_gpio_set_input(reinterpret_cast<void*>(handle),
        static_cast<uint32_t>(node), static_cast<uint32_t>(pin), high ? 1u : 0u));
}

extern "C" JNIEXPORT jdouble JNICALL
Java_dev_virtualesp32_C6SimulationRuntime_nativeNowNs(JNIEnv*, jclass, jlong handle) {
    return handle ? esp32sim_net_now_ns(reinterpret_cast<void*>(handle)) : 0.0;
}
