#include <jni.h>
#include <android/native_window_jni.h>

#include <string>

#include "zenith_vulkan_presenter.h"

using zenith::AhbApi;
using zenith::PostProcessConfig;
using zenith::ZenithVulkanPresenter;

namespace {

ZenithVulkanPresenter* fromHandle(jlong handle) {
    return reinterpret_cast<ZenithVulkanPresenter*>(handle);
}

AhbApi& sharedAhbApi() {
    static AhbApi api;
    api.load();
    return api;
}

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_limelight_binding_video_VulkanVideoBridge_nativeIsSupported(
        JNIEnv* /* env */, jclass /* clazz */) {
    return ZenithVulkanPresenter::probeSupport(nullptr) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_limelight_binding_video_VulkanVideoBridge_nativeProbeGpuName(
        JNIEnv* env, jclass /* clazz */) {
    std::string name;
    if (!ZenithVulkanPresenter::probeSupport(&name) || name.empty()) {
        return nullptr;
    }
    return env->NewStringUTF(name.c_str());
}

JNIEXPORT jlong JNICALL
Java_com_limelight_binding_video_VulkanVideoBridge_nativeCreate(
        JNIEnv* env, jclass /* clazz */,
        jobject surface, jint surfaceW, jint surfaceH, jint videoW, jint videoH,
        jstring pipelineCachePath,
        jint upscalerMode, jfloat sharpness01,
        jboolean debanding, jboolean fakeHdr, jboolean stretchVideo,
        jboolean allowFrameDrop, jint colorSpaceHint, jboolean fullRangeHint) {
    if (!surface) {
        return 0;
    }
    ANativeWindow* win = ANativeWindow_fromSurface(env, surface);
    if (!win) {
        return 0;
    }
    std::string cachePath;
    if (pipelineCachePath) {
        const char* chars = env->GetStringUTFChars(pipelineCachePath, nullptr);
        if (chars) {
            cachePath.assign(chars);
            env->ReleaseStringUTFChars(pipelineCachePath, chars);
        }
    }
    PostProcessConfig initCfg;
    initCfg.upscalerMode = upscalerMode;
    initCfg.sharpness01 = sharpness01;
    initCfg.debanding = (debanding == JNI_TRUE);
    initCfg.fakeHdr = (fakeHdr == JNI_TRUE);
    initCfg.stretchVideo = (stretchVideo == JNI_TRUE);

    auto* presenter = new ZenithVulkanPresenter(
            win, surfaceW, surfaceH, videoW, videoH, cachePath, initCfg,
            allowFrameDrop == JNI_TRUE, colorSpaceHint, fullRangeHint == JNI_TRUE);
    if (!presenter->initialize()) {
        delete presenter;
        return 0;
    }
    return reinterpret_cast<jlong>(presenter);
}

JNIEXPORT void JNICALL
Java_com_limelight_binding_video_VulkanVideoBridge_nativeResize(
        JNIEnv* /* env */, jclass /* clazz */, jlong handle, jint surfaceW, jint surfaceH) {
    if (auto* p = fromHandle(handle)) {
        p->onSurfaceResized(surfaceW, surfaceH);
    }
}

JNIEXPORT void JNICALL
Java_com_limelight_binding_video_VulkanVideoBridge_nativeSetConfig(
        JNIEnv* /* env */, jclass /* clazz */, jlong handle,
        jint upscalerMode, jfloat sharpness01,
        jboolean debanding, jboolean fakeHdr, jboolean stretchVideo,
        jfloat brightness, jfloat contrast, jfloat gamma, jfloat saturation) {
    auto* p = fromHandle(handle);
    if (!p) {
        return;
    }
    PostProcessConfig cfg;
    cfg.upscalerMode = upscalerMode;
    cfg.sharpness01 = sharpness01;
    cfg.debanding = (debanding == JNI_TRUE);
    cfg.fakeHdr = (fakeHdr == JNI_TRUE);
    cfg.stretchVideo = (stretchVideo == JNI_TRUE);
    cfg.brightness = brightness;
    cfg.contrast = contrast;
    cfg.gamma = gamma;
    cfg.saturation = saturation;
    p->setConfig(cfg);
}

JNIEXPORT void JNICALL
Java_com_limelight_binding_video_VulkanVideoBridge_nativeSetColorMetadata(
        JNIEnv* /* env */, jclass /* clazz */, jlong handle,
        jint colorSpaceHint, jboolean fullRangeHint) {
    if (auto* p = fromHandle(handle)) {
        p->setColorMetadata(colorSpaceHint, fullRangeHint == JNI_TRUE);
    }
}

JNIEXPORT void JNICALL
Java_com_limelight_binding_video_VulkanVideoBridge_nativeSetWarmupTier(
        JNIEnv* /* env */, jclass /* clazz */, jlong handle, jint tier) {
    if (auto* p = fromHandle(handle)) {
        p->setWarmupTier(tier);
    }
}

JNIEXPORT jboolean JNICALL
Java_com_limelight_binding_video_VulkanVideoBridge_nativeRenderFrame(
        JNIEnv* env, jclass /* clazz */, jlong handle,
        jobject hardwareBuffer, jint cropLeft, jint cropTop, jint cropRight, jint cropBottom) {
    auto* p = fromHandle(handle);
    if (!p || !hardwareBuffer) {
        return JNI_FALSE;
    }
    auto& ahbApi = sharedAhbApi();
    if (!ahbApi.fromHardwareBuffer) {
        return JNI_FALSE;
    }
    AHardwareBuffer* ahb = ahbApi.fromHardwareBuffer(env, hardwareBuffer);
    if (!ahb) {
        return JNI_FALSE;
    }
    return p->renderFrame(ahb, cropLeft, cropTop, cropRight, cropBottom) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jfloat JNICALL
Java_com_limelight_binding_video_VulkanVideoBridge_nativeGetLastFrameGpuMs(
        JNIEnv* /* env */, jclass /* clazz */, jlong handle) {
    auto* p = fromHandle(handle);
    return p ? p->getLastFrameGpuMs() : -1.0f;
}

JNIEXPORT jint JNICALL
Java_com_limelight_binding_video_VulkanVideoBridge_nativeGetActiveStatusFlags(
        JNIEnv* /* env */, jclass /* clazz */, jlong handle) {
    auto* p = fromHandle(handle);
    return p ? p->getActiveStatusFlags() : 0;
}

JNIEXPORT void JNICALL
Java_com_limelight_binding_video_VulkanVideoBridge_nativeDestroy(
        JNIEnv* /* env */, jclass /* clazz */, jlong handle) {
    delete fromHandle(handle);
}

} // extern "C"
