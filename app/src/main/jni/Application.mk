# Application.mk for Moonlight

# Our minimum version matches app/build.gradle minSdk 23
APP_PLATFORM := android-23

# Required for Google Oboe Prefab (c++_shared)
APP_STL := c++_shared

# We support 16KB pages
APP_SUPPORT_FLEXIBLE_PAGE_SIZES := true
