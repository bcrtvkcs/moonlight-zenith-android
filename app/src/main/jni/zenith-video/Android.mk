LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := zenith_video
LOCAL_SRC_FILES := zenith_vulkan_presenter.cpp \
                   video_jni.cpp

LOCAL_C_INCLUDES := $(LOCAL_PATH) \
                    $(LOCAL_PATH)/shaders

LOCAL_CPPFLAGS := -std=c++17

ifeq ($(NDK_DEBUG),1)
LOCAL_CPPFLAGS += -O1
else
LOCAL_CPPFLAGS += -O3 -fvisibility=hidden -fvisibility-inlines-hidden -flto=thin
LOCAL_LDFLAGS += -flto=thin
endif

LOCAL_LDLIBS := -landroid -llog -ldl
LOCAL_BRANCH_PROTECTION := standard

include $(BUILD_SHARED_LIBRARY)
