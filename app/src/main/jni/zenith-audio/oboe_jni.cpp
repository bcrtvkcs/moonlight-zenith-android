#include <jni.h>

#include <memory>
#include <string>
#include <vector>

#include "oboe_audio_engine.h"

using zenith::OboeAudioEngine;
using EngineHandle = std::shared_ptr<OboeAudioEngine>;

namespace {

EngineHandle* fromHandle(jlong handle) {
    return reinterpret_cast<EngineHandle*>(handle);
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_limelight_binding_audio_OboeAudioRenderer_nativeCreateAndOpen(
        JNIEnv* /* env */, jclass /* clazz */,
        jint sampleRate, jint channelCount, jint samplesPerFrame,
        jboolean enableAudioFx, jboolean bluetoothRoute, jint sdkInt) {
    auto engine = std::make_shared<OboeAudioEngine>(
            sampleRate, channelCount, samplesPerFrame,
            enableAudioFx == JNI_TRUE, bluetoothRoute == JNI_TRUE, sdkInt);
    if (engine->open() != 0) {
        engine->close();
        return 0;
    }
    return reinterpret_cast<jlong>(new EngineHandle(std::move(engine)));
}

JNIEXPORT void JNICALL
Java_com_limelight_binding_audio_OboeAudioRenderer_nativeSetBluetoothRoute(
        JNIEnv* /* env */, jclass /* clazz */, jlong handle, jboolean bluetoothRoute) {
    auto* ptr = fromHandle(handle);
    if (!ptr || !(*ptr)) {
        return;
    }
    (*ptr)->setBluetoothRoute(bluetoothRoute == JNI_TRUE);
}

JNIEXPORT jint JNICALL
Java_com_limelight_binding_audio_OboeAudioRenderer_nativeStart(
        JNIEnv* /* env */, jclass /* clazz */, jlong handle) {
    auto* ptr = fromHandle(handle);
    if (!ptr || !(*ptr)) {
        return -1;
    }
    return (*ptr)->start();
}

JNIEXPORT void JNICALL
Java_com_limelight_binding_audio_OboeAudioRenderer_nativeStop(
        JNIEnv* /* env */, jclass /* clazz */, jlong handle) {
    auto* ptr = fromHandle(handle);
    if (!ptr || !(*ptr)) {
        return;
    }
    (*ptr)->stop();
}

JNIEXPORT void JNICALL
Java_com_limelight_binding_audio_OboeAudioRenderer_nativeWrite(
        JNIEnv* env, jclass /* clazz */, jlong handle, jshortArray audioData, jint length) {
    auto* ptr = fromHandle(handle);
    if (!ptr || !(*ptr) || !audioData || length <= 0) {
        return;
    }
    // Copy via GetShortArrayRegion into a stack buffer for all standard Opus frames (<= 4096 shorts)
    // to avoid heap allocations and ART GC pinning while acquiring producerMutex_.
    constexpr jint kStackSamples = 4096;
    if (length <= kStackSamples) {
        jshort stackBuf[kStackSamples];
        env->GetShortArrayRegion(audioData, 0, length, stackBuf);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return;
        }
        (*ptr)->writeSamples(reinterpret_cast<const int16_t*>(stackBuf), length);
    } else {
        std::vector<int16_t> heapBuf(static_cast<size_t>(length));
        env->GetShortArrayRegion(audioData, 0, length, reinterpret_cast<jshort*>(heapBuf.data()));
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return;
        }
        (*ptr)->writeSamples(heapBuf.data(), length);
    }
}

JNIEXPORT void JNICALL
Java_com_limelight_binding_audio_OboeAudioRenderer_nativeCleanup(
        JNIEnv* /* env */, jclass /* clazz */, jlong handle) {
    auto* ptr = fromHandle(handle);
    if (!ptr) {
        return;
    }
    if (*ptr) {
        (*ptr)->close();
    }
    delete ptr;
}

JNIEXPORT jint JNICALL
Java_com_limelight_binding_audio_OboeAudioRenderer_nativeGetSessionId(
        JNIEnv* /* env */, jclass /* clazz */, jlong handle) {
    auto* ptr = fromHandle(handle);
    if (!ptr || !(*ptr)) {
        return -1;
    }
    return (*ptr)->getSessionId();
}

JNIEXPORT jstring JNICALL
Java_com_limelight_binding_audio_OboeAudioRenderer_nativeGetDiagnostics(
        JNIEnv* env, jclass /* clazz */, jlong handle) {
    auto* ptr = fromHandle(handle);
    if (!ptr || !(*ptr)) {
        return env->NewStringUTF("inactive");
    }
    std::string summary = (*ptr)->getDiagnosticsSummary();
    return env->NewStringUTF(summary.c_str());
}

JNIEXPORT jboolean JNICALL
Java_com_limelight_binding_audio_OboeAudioRenderer_nativeIsMMapSupported(
        JNIEnv* /* env */, jclass /* clazz */) {
    return OboeAudioEngine::isMMapSupported() ? JNI_TRUE : JNI_FALSE;
}

} // extern "C"
