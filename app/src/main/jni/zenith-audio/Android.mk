LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := zenith_audio
LOCAL_SRC_FILES := oboe_audio_engine.cpp \
                   oboe_jni.cpp

LOCAL_CPPFLAGS := -std=c++17

ifeq ($(NDK_DEBUG),1)
LOCAL_CPPFLAGS += -O1
else
LOCAL_CPPFLAGS += -O3 -fvisibility=hidden -fvisibility-inlines-hidden -flto=thin
LOCAL_LDFLAGS += -flto=thin
endif

LOCAL_SHARED_LIBRARIES := oboe
LOCAL_LDLIBS := -llog
LOCAL_BRANCH_PROTECTION := standard

include $(BUILD_SHARED_LIBRARY)

$(call import-module,prefab/oboe)
