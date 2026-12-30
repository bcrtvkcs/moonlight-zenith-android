package com.limelight.preferences;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.preference.PreferenceManager;
import android.view.Display;

import com.limelight.binding.input.MouseSpeedScaler;
import com.limelight.nvstream.jni.MoonBridge;

public class PreferenceConfiguration {
    public enum FormatOption {
        AUTO,
        FORCE_AV1,
        FORCE_HEVC,
        FORCE_H264,
    };

    public enum AnalogStickForScrolling {
        NONE,
        RIGHT,
        LEFT
    }

    private static final String LEGACY_RES_FPS_PREF_STRING = "list_resolution_fps";
    private static final String LEGACY_ENABLE_51_SURROUND_PREF_STRING = "checkbox_51_surround";

    static final String RESOLUTION_PREF_STRING = "list_resolution";
    static final String FPS_PREF_STRING = "list_fps";
    static final String BITRATE_PREF_STRING = "seekbar_bitrate_kbps";
    private static final String BITRATE_PREF_OLD_STRING = "seekbar_bitrate";
    private static final String STRETCH_PREF_STRING = "checkbox_stretch_video";
    private static final String SENSOR_LANDSCAPE_PREF_STRING = "checkbox_sensor_landscape";
    private static final String SOPS_PREF_STRING = "checkbox_enable_sops";
    private static final String DISABLE_TOASTS_PREF_STRING = "checkbox_disable_warnings";
    public static final String HOST_AUDIO_PREF_STRING = "checkbox_host_audio";
    public static final String CLIENT_AUDIO_PREF_STRING = "checkbox_client_audio";
    private static final String DEADZONE_PREF_STRING = "seekbar_deadzone";
    private static final String OSC_OPACITY_PREF_STRING = "seekbar_osc_opacity";
    private static final String LANGUAGE_PREF_STRING = "list_languages";
    public static final String THEME_MODE_PREF_STRING = "list_theme_mode";
    public static final String PURE_BLACK_THEME_PREF_STRING = "checkbox_pure_black_theme";
    public static final String UI_STYLE_PREF_STRING = "list_ui_style";
    public static final String LIQUID_GLASS_STYLE_PREF_STRING = "list_liquid_glass_style";
    public static final String GLASS_BLUR_PREF_STRING = "seekbar_glass_blur";
    public static final String GLASS_REFRACTION_AMOUNT_PREF_STRING = "seekbar_glass_refraction_amount";
    public static final String GLASS_REFRACTION_HEIGHT_PREF_STRING = "seekbar_glass_refraction_height";
    public static final String GLASS_CHROMATIC_ABERRATION_PREF_STRING = "checkbox_glass_chromatic_aberration";
    public static final String GLASS_DEPTH_EFFECT_PREF_STRING = "checkbox_glass_depth_effect";
    public static final String GLASS_SURFACE_OPACITY_PREF_STRING = "seekbar_glass_surface_opacity";
    public static final String GLASS_HIGHLIGHT_INTENSITY_PREF_STRING = "seekbar_glass_highlight_intensity";
    public static final String GLASS_VIBRANCY_PREF_STRING = "checkbox_glass_vibrancy";
    public static final String UI_BACKGROUND_SOURCE_PREF_STRING = "list_ui_background_source";
    public static final String UI_BACKGROUND_PICK_IMAGE_PREF_STRING = "pref_ui_background_pick_image";
    public static final String UI_BACKGROUND_TINT_MODE_PREF_STRING = "list_ui_background_tint_mode";
    public static final String UI_BACKGROUND_TINT_OPACITY_PREF_STRING = "seekbar_ui_background_tint_opacity";
    public static final String UI_BACKGROUND_BLUR_PREF_STRING = "seekbar_ui_background_blur";
    public static final String SETTINGS_NAV_STYLE_PREF_STRING = "list_settings_nav_style";
    public static final String SETTINGS_NAV_STYLE_TABS = "tabs";
    public static final String SETTINGS_NAV_STYLE_FLOATING_BOTTOM_BAR = "floating_bottom_bar";
    public static final String DEFAULT_SETTINGS_NAV_STYLE = SETTINGS_NAV_STYLE_TABS;
    public static final String DEFAULT_THEME_MODE = "dynamic";
    public static final String DEFAULT_UI_STYLE = "material3";
    public static final String UI_STYLE_LIQUID_GLASS = "liquid_glass";
    public static final String DEFAULT_LIQUID_GLASS_STYLE = "frosted";
    public static final String LIQUID_GLASS_STYLE_CUSTOM = "custom";
    public static final int DEFAULT_GLASS_BLUR = 10;
    public static final int DEFAULT_GLASS_REFRACTION_AMOUNT = 26;
    public static final int DEFAULT_GLASS_REFRACTION_HEIGHT = 16;
    public static final boolean DEFAULT_GLASS_CHROMATIC_ABERRATION = true;
    public static final boolean DEFAULT_GLASS_DEPTH_EFFECT = false;
    public static final int DEFAULT_GLASS_SURFACE_OPACITY = 24;
    public static final int DEFAULT_GLASS_HIGHLIGHT_INTENSITY = 78;
    public static final boolean DEFAULT_GLASS_VIBRANCY = true;
    public static final String DEFAULT_UI_BACKGROUND_SOURCE = "none";
    public static final String UI_BACKGROUND_SOURCE_CUSTOM = "custom_image";
    public static final String UI_BACKGROUND_SOURCE_WALLPAPER = "wallpaper";
    public static final String DEFAULT_UI_BACKGROUND_TINT_MODE = "theme_surface";
    public static final int DEFAULT_UI_BACKGROUND_TINT_OPACITY = 45;
    public static final int DEFAULT_UI_BACKGROUND_BLUR = 0;
    private static final boolean DEFAULT_PURE_BLACK_THEME = false;
    private static final String SMALL_ICONS_PREF_STRING = "checkbox_small_icon_mode";
    private static final String MULTI_CONTROLLER_PREF_STRING = "checkbox_multi_controller";
    static final String AUDIO_CONFIG_PREF_STRING = "list_audio_config";
    public static final String AUDIO_BACKEND_PREF_STRING = "list_audio_backend";
    public static final String AUDIO_BACKEND_AUTO = "auto";
    public static final String AUDIO_BACKEND_OBOE = "oboe";
    public static final String AUDIO_BACKEND_AUDIOTRACK = "audiotrack";
    public static final String DEFAULT_AUDIO_BACKEND = AUDIO_BACKEND_OBOE;
    private static final String USB_DRIVER_PREF_SRING = "checkbox_usb_driver";
    private static final String VIDEO_FORMAT_PREF_STRING = "video_format";
    private static final String ONSCREEN_CONTROLLER_PREF_STRING = "checkbox_show_onscreen_controls";
    private static final String ONLY_L3_R3_PREF_STRING = "checkbox_only_show_L3R3";
    private static final String SHOW_GUIDE_BUTTON_PREF_STRING = "checkbox_show_guide_button";
    private static final String LEGACY_DISABLE_FRAME_DROP_PREF_STRING = "checkbox_disable_frame_drop";
    private static final String ENABLE_HDR_PREF_STRING = "checkbox_enable_hdr";
    private static final String ENABLE_PIP_PREF_STRING = "checkbox_enable_pip";
    public static final String PIP_CONTROLS_PREF_STRING = "list_pip_controls";
    public static final String PIP_CONTROLS_NONE = "none";
    public static final String PIP_CONTROLS_PLAY_PAUSE = "play_pause";
    public static final String PIP_CONTROLS_TRACK = "track";
    public static final String DEFAULT_PIP_CONTROLS = PIP_CONTROLS_TRACK;
    private static final String ENABLE_PERF_OVERLAY_STRING = "checkbox_enable_perf_overlay";
    public static final String PERF_OVERLAY_STYLE_PREF_STRING = "list_perf_overlay_style";
    public static final String PERF_OVERLAY_STYLE_DETAILED = "detailed";
    public static final String PERF_OVERLAY_STYLE_COMPACT = "compact";
    public static final String DEFAULT_PERF_OVERLAY_STYLE = PERF_OVERLAY_STYLE_DETAILED;
    public static final String ENABLE_ADPF_PREF_STRING = "checkbox_enable_adpf";
    public static final String CODEC_DIAGNOSTICS_PREF_STRING = "pref_codec_diagnostics";
    public static final String SNAPPY_INPUT_PREF_STRING = "checkbox_snappy_input";
    public static final String ASYNC_VIDEO_DECODER_PREF_STRING = "checkbox_async_video_decoder";
    public static final String VIDEO_UPSCALER_PREF_STRING = "list_video_upscaler";
    public static final String VIDEO_UPSCALER_NONE = "none";
    public static final String VIDEO_UPSCALER_SGSR = "sgsr";
    public static final String VIDEO_UPSCALER_SGSR_HQ = "sgsr_hq";
    public static final String VIDEO_UPSCALER_FSR1 = "fsr1";
    public static final String VIDEO_UPSCALER_NIS = "nis";
    public static final String VIDEO_UPSCALER_CAS = "cas";
    public static final String DEFAULT_VIDEO_UPSCALER = VIDEO_UPSCALER_NONE;
    public static final String VIDEO_SHARPNESS_PREF_STRING = "seekbar_video_sharpness";
    public static final int DEFAULT_VIDEO_SHARPNESS = 50;
    public static final String VIDEO_DEBANDING_PREF_STRING = "checkbox_video_debanding";
    public static final boolean DEFAULT_VIDEO_DEBANDING = false;
    public static final String VIDEO_FAKE_HDR_PREF_STRING = "checkbox_video_fake_hdr";
    public static final boolean DEFAULT_VIDEO_FAKE_HDR = false;
    private static final String BIND_ALL_USB_STRING = "checkbox_usb_bind_all";
    private static final String MOUSE_EMULATION_STRING = "checkbox_mouse_emulation";
    private static final String ANALOG_SCROLLING_PREF_STRING = "analog_scrolling";
    private static final String MOUSE_NAV_BUTTONS_STRING = "checkbox_mouse_nav_buttons";
    public static final String SMART_KEYBOARD_PREF_STRING = "checkbox_smart_keyboard";
    public static final String HOST_KEYBOARD_LAYOUT_PREF_STRING = "list_host_keyboard_layout";
    static final String UNLOCK_FPS_STRING = "checkbox_unlock_fps";
    private static final String VIBRATE_OSC_PREF_STRING = "checkbox_vibrate_osc";
    private static final String VIBRATE_FALLBACK_PREF_STRING = "checkbox_vibrate_fallback";
    private static final String VIBRATE_FALLBACK_STRENGTH_PREF_STRING = "seekbar_vibrate_fallback_strength";
    private static final String FLIP_FACE_BUTTONS_PREF_STRING = "checkbox_flip_face_buttons";
    public static final String TOUCHSCREEN_TRACKPAD_PREF_STRING = "checkbox_touchscreen_trackpad";
    public static final String PINCH_TO_ZOOM_PREF_STRING = "checkbox_pinch_to_zoom";
    public static final String INERTIAL_SCROLL_PREF_STRING = "checkbox_inertial_scroll";
    public static final boolean DEFAULT_PINCH_TO_ZOOM = true;
    public static final boolean DEFAULT_INERTIAL_SCROLL = true;
    public static final String TOUCH_MOUSE_SPEED_PREF_STRING = "seekbar_touch_mouse_speed";
    public static final String PHYSICAL_MOUSE_SPEED_PREF_STRING = "seekbar_physical_mouse_speed";
    public static final String GAMEPAD_MOUSE_SPEED_PREF_STRING = "seekbar_gamepad_mouse_speed";
    private static final String LATENCY_TOAST_PREF_STRING = "checkbox_enable_post_stream_toast";
    private static final String FRAME_PACING_PREF_STRING = "frame_pacing";
    public static final String ABSOLUTE_MOUSE_MODE_PREF_STRING = "checkbox_absolute_mouse_mode";
    private static final String ENABLE_AUDIO_FX_PREF_STRING = "checkbox_enable_audiofx";
    private static final String REDUCE_REFRESH_RATE_PREF_STRING = "checkbox_reduce_refresh_rate";
    private static final String FULL_RANGE_PREF_STRING = "checkbox_full_range";
    private static final String GAMEPAD_TOUCHPAD_AS_MOUSE_PREF_STRING = "checkbox_gamepad_touchpad_as_mouse";
    private static final String GAMEPAD_MOTION_SENSORS_PREF_STRING = "checkbox_gamepad_motion_sensors";
    private static final String GAMEPAD_MOTION_FALLBACK_PREF_STRING = "checkbox_gamepad_motion_fallback";

    private static final String NATIVE_TOUCH_LONG_PRESS_PREF_STRING = "checkbox_native_touch_long_press";
    private static final String NATIVE_TOUCH_LONG_PRESS_DURATION_PREF_STRING = "list_native_touch_long_press_duration";
    
    private static final boolean DEFAULT_NATIVE_TOUCH_LONG_PRESS = true;
    private static final int DEFAULT_NATIVE_TOUCH_LONG_PRESS_DURATION = 500;

    static final String DEFAULT_RESOLUTION = "1280x720";
    static final String DEFAULT_FPS = "60";
    private static final boolean DEFAULT_STRETCH = false;
    private static final boolean DEFAULT_SENSOR_LANDSCAPE = true;
    private static final boolean DEFAULT_SOPS = true;
    private static final boolean DEFAULT_DISABLE_TOASTS = false;
    public static final boolean DEFAULT_HOST_AUDIO = false;
    public static final boolean DEFAULT_CLIENT_AUDIO = true;
    private static final int DEFAULT_DEADZONE = 7;
    private static final int DEFAULT_OPACITY = 90;
    public static final String DEFAULT_LANGUAGE = "default";
    private static final boolean DEFAULT_MULTI_CONTROLLER = true;
    private static final boolean DEFAULT_USB_DRIVER = true;
    private static final String DEFAULT_VIDEO_FORMAT = "auto";

    private static final boolean ONSCREEN_CONTROLLER_DEFAULT = false;
    private static final boolean ONLY_L3_R3_DEFAULT = false;
    private static final boolean SHOW_GUIDE_BUTTON_DEFAULT = true;
    private static final boolean DEFAULT_ENABLE_HDR = false;
    private static final boolean DEFAULT_ENABLE_PIP = false;
    private static final boolean DEFAULT_ENABLE_PERF_OVERLAY = false;
    private static final boolean DEFAULT_ENABLE_ADPF = true;
    private static final boolean DEFAULT_SNAPPY_INPUT = false;
    private static final boolean DEFAULT_ASYNC_VIDEO_DECODER = false;
    private static final boolean DEFAULT_BIND_ALL_USB = false;
    private static final boolean DEFAULT_MOUSE_EMULATION = true;
    private static final String DEFAULT_ANALOG_STICK_FOR_SCROLLING = "right";
    private static final boolean DEFAULT_MOUSE_NAV_BUTTONS = false;
    private static final boolean DEFAULT_SMART_KEYBOARD = false;
    public static final String DEFAULT_HOST_KEYBOARD_LAYOUT = "auto";
    private static final boolean DEFAULT_UNLOCK_FPS = false;
    private static final boolean DEFAULT_VIBRATE_OSC = true;
    private static final boolean DEFAULT_VIBRATE_FALLBACK = false;
    private static final int DEFAULT_VIBRATE_FALLBACK_STRENGTH = 100;
    private static final boolean DEFAULT_FLIP_FACE_BUTTONS = false;
    private static final boolean DEFAULT_TOUCHSCREEN_TRACKPAD = true;
    public static final int DEFAULT_MOUSE_SPEED_TENTHS = MouseSpeedScaler.DEFAULT_SPEED_TENTHS;
    private static final String DEFAULT_AUDIO_CONFIG = "2"; // Stereo
    private static final boolean DEFAULT_LATENCY_TOAST = false;
    private static final String DEFAULT_FRAME_PACING = "latency";
    private static final boolean DEFAULT_ABSOLUTE_MOUSE_MODE = false;
    private static final boolean DEFAULT_ENABLE_AUDIO_FX = false;
    private static final boolean DEFAULT_REDUCE_REFRESH_RATE = false;
    private static final boolean DEFAULT_FULL_RANGE = false;
    private static final boolean DEFAULT_GAMEPAD_TOUCHPAD_AS_MOUSE = false;
    private static final boolean DEFAULT_GAMEPAD_MOTION_SENSORS = true;
    private static final boolean DEFAULT_GAMEPAD_MOTION_FALLBACK = false;

    public static final int FRAME_PACING_MIN_LATENCY = 0;
    public static final int FRAME_PACING_BALANCED = 1;
    public static final int FRAME_PACING_CAP_FPS = 2;
    public static final int FRAME_PACING_MAX_SMOOTHNESS = 3;
    public static final int FRAME_PACING_ULTRA_LOW_LATENCY = 4;
    public static final int FRAME_PACING_RAW = 5;

    public static final String RES_360P = "640x360";
    public static final String RES_480P = "854x480";
    public static final String RES_720P = "1280x720";
    public static final String RES_1080P = "1920x1080";
    public static final String RES_1440P = "2560x1440";
    public static final String RES_4K = "3840x2160";
    public static final String RES_NATIVE = "Native";

    public int width, height, fps;
    public int bitrate;
    public FormatOption videoFormat;
    public int deadzonePercentage;
    public int oscOpacity;
    public boolean stretchVideo, sensorLandscape, enableSops, playHostAudio, playClientAudio, disableWarnings;
    public String language;
    public String themeMode;
    public boolean pureBlackTheme;
    public String uiStyle;
    public String settingsNavStyle;
    public String liquidGlassStyle;
    public int glassBlurDp;
    public int glassRefractionAmountDp;
    public int glassRefractionHeightDp;
    public boolean glassChromaticAberration;
    public boolean glassDepthEffect;
    public int glassSurfaceOpacity;
    public int glassHighlightIntensity;
    public boolean glassVibrancy;
    public String uiBackgroundSource;
    public String uiBackgroundTintMode;
    public int uiBackgroundTintOpacity;
    public int uiBackgroundBlur;
    public boolean smallIconMode, multiController, usbDriver, flipFaceButtons;
    public boolean onscreenController;
    public boolean onlyL3R3;
    public boolean showGuideButton;
    public boolean enableHdr;
    public boolean enablePip;
    public String pipControls;
    public boolean enablePerfOverlay;
    public String perfOverlayStyle;
    public boolean enableAdpf;
    public boolean snappyInput;
    public boolean enableAsyncVideoDecoder;
    public String videoUpscaler;
    public int videoSharpness;
    public boolean videoDebanding;
    public boolean videoFakeHdr;
    public boolean enableLatencyToast;
    public boolean bindAllUsb;
    public boolean mouseEmulation;
    public AnalogStickForScrolling analogStickForScrolling;
    public boolean mouseNavButtons;
    public boolean smartKeyboard;
    public String hostKeyboardLayout;
    public boolean unlockFps;
    public boolean vibrateOsc;
    public boolean vibrateFallbackToDevice;
    public int vibrateFallbackToDeviceStrength;
    public boolean nativeTouchLongPress;
    public int nativeTouchLongPressDuration;
    public boolean touchscreenTrackpad;
    public boolean pinchToZoom;
    public boolean inertialScroll;
    public int touchMouseSpeedTenths;
    public int physicalMouseSpeedTenths;
    public int gamepadMouseSpeedTenths;
    public MoonBridge.AudioConfiguration audioConfiguration;
    public String audioBackend;
    public int framePacing;
    public boolean absoluteMouseMode;
    public boolean enableAudioFx;
    public boolean reduceRefreshRate;
    public boolean fullRange;
    public boolean gamepadMotionSensors;
    public boolean gamepadTouchpadAsMouse;
    public boolean gamepadMotionSensorsFallbackToDevice;

    public double getTouchMouseSpeedMultiplier() {
        return MouseSpeedScaler.multiplierFromTenths(touchMouseSpeedTenths);
    }

    public double getPhysicalMouseSpeedMultiplier() {
        return MouseSpeedScaler.multiplierFromTenths(physicalMouseSpeedTenths);
    }

    public double getGamepadMouseSpeedMultiplier() {
        return MouseSpeedScaler.multiplierFromTenths(gamepadMouseSpeedTenths);
    }

    public static boolean isNativeResolution(int width, int height) {
        // It's not a native resolution if it matches an existing resolution option
        if (width == 640 && height == 360) {
            return false;
        }
        else if (width == 854 && height == 480) {
            return false;
        }
        else if (width == 1280 && height == 720) {
            return false;
        }
        else if (width == 1920 && height == 1080) {
            return false;
        }
        else if (width == 2560 && height == 1440) {
            return false;
        }
        else if (width == 3840 && height == 2160) {
            return false;
        }

        return true;
    }

    // If we have a screen that has semi-square dimensions, we may want to change our behavior
    // to allow any orientation and vertical+horizontal resolutions.
    public static boolean isSquarishScreen(int width, int height) {
        float longDim = Math.max(width, height);
        float shortDim = Math.min(width, height);

        // We just put the arbitrary cutoff for a square-ish screen at 1.3
        return longDim / shortDim < 1.3f;
    }

    public static boolean isSquarishScreen(Display display) {
        int width, height;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            width = display.getMode().getPhysicalWidth();
            height = display.getMode().getPhysicalHeight();
        }
        else {
            width = display.getWidth();
            height = display.getHeight();
        }

        return isSquarishScreen(width, height);
    }

    private static String convertFromLegacyResolutionString(String resString) {
        if (resString.equalsIgnoreCase("360p")) {
            return RES_360P;
        }
        else if (resString.equalsIgnoreCase("480p")) {
            return RES_480P;
        }
        else if (resString.equalsIgnoreCase("720p")) {
            return RES_720P;
        }
        else if (resString.equalsIgnoreCase("1080p")) {
            return RES_1080P;
        }
        else if (resString.equalsIgnoreCase("1440p")) {
            return RES_1440P;
        }
        else if (resString.equalsIgnoreCase("4K")) {
            return RES_4K;
        }
        else {
            // Should be unreachable
            return RES_720P;
        }
    }

    private static int getWidthFromResolutionString(String resString) {
        return Integer.parseInt(resString.split("x")[0]);
    }

    private static int getHeightFromResolutionString(String resString) {
        return Integer.parseInt(resString.split("x")[1]);
    }

    private static String getResolutionString(int width, int height) {
        switch (height) {
            case 360:
                return RES_360P;
            case 480:
                return RES_480P;
            default:
            case 720:
                return RES_720P;
            case 1080:
                return RES_1080P;
            case 1440:
                return RES_1440P;
            case 2160:
                return RES_4K;
        }
    }

    public static int getDefaultBitrate(String resString, String fpsString) {
        int width = getWidthFromResolutionString(resString);
        int height = getHeightFromResolutionString(resString);
        int fps = Integer.parseInt(fpsString);

        // This logic is shamelessly stolen from Moonlight Qt:
        // https://github.com/moonlight-stream/moonlight-qt/blob/master/app/settings/streamingpreferences.cpp

        // Don't scale bitrate linearly beyond 60 FPS. It's definitely not a linear
        // bitrate increase for frame rate once we get to values that high.
        double frameRateFactor = (fps <= 60 ? fps : (Math.sqrt(fps / 60.f) * 60.f)) / 30.f;

        // TODO: Collect some empirical data to see if these defaults make sense.
        // We're just using the values that the Shield used, as we have for years.
        int[] pixelVals = {
            640 * 360,
            854 * 480,
            1280 * 720,
            1920 * 1080,
            2560 * 1440,
            3840 * 2160,
            -1,
        };
        int[] factorVals = {
            1,
            2,
            5,
            10,
            20,
            40,
            -1
        };

        // Calculate the resolution factor by linear interpolation of the resolution table
        float resolutionFactor;
        int pixels = width * height;
        for (int i = 0; ; i++) {
            if (pixels == pixelVals[i]) {
                // We can bail immediately for exact matches
                resolutionFactor = factorVals[i];
                break;
            }
            else if (pixels < pixelVals[i]) {
                if (i == 0) {
                    // Never go below the lowest resolution entry
                    resolutionFactor = factorVals[i];
                }
                else {
                    // Interpolate between the entry greater than the chosen resolution (i) and the entry less than the chosen resolution (i-1)
                    resolutionFactor = ((float)(pixels - pixelVals[i-1]) / (pixelVals[i] - pixelVals[i-1])) * (factorVals[i] - factorVals[i-1]) + factorVals[i-1];
                }
                break;
            }
            else if (pixelVals[i] == -1) {
                // Never go above the highest resolution entry
                resolutionFactor = factorVals[i-1];
                break;
            }
        }

        return (int)Math.round(resolutionFactor * frameRateFactor) * 1000;
    }

    public static boolean getDefaultSmallMode(Context context) {
        PackageManager manager = context.getPackageManager();
        if (manager != null) {
            // TVs shouldn't use small mode by default
            if (manager.hasSystemFeature(PackageManager.FEATURE_TELEVISION)) {
                return false;
            }

            // API 21 uses LEANBACK instead of TELEVISION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                if (manager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) {
                    return false;
                }
            }
        }

        // Use small mode on anything smaller than a 7" tablet
        return false;
    }

    public static int getDefaultBitrate(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        return getDefaultBitrate(
                prefs.getString(RESOLUTION_PREF_STRING, DEFAULT_RESOLUTION),
                prefs.getString(FPS_PREF_STRING, DEFAULT_FPS));
    }

    private static FormatOption getVideoFormatValue(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);

        String str = prefs.getString(VIDEO_FORMAT_PREF_STRING, DEFAULT_VIDEO_FORMAT);
        if (str.equals("auto")) {
            return FormatOption.AUTO;
        }
        else if (str.equals("forceav1")) {
            return FormatOption.FORCE_AV1;
        }
        else if (str.equals("forceh265")) {
            return FormatOption.FORCE_HEVC;
        }
        else if (str.equals("neverh265")) {
            return FormatOption.FORCE_H264;
        }
        else {
            // Should never get here
            return FormatOption.AUTO;
        }
    }

    private static int getFramePacingValue(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);

        // Migrate legacy never drop frames option to the new location
        if (prefs.contains(LEGACY_DISABLE_FRAME_DROP_PREF_STRING)) {
            boolean legacyNeverDropFrames = prefs.getBoolean(LEGACY_DISABLE_FRAME_DROP_PREF_STRING, false);
            prefs.edit()
                    .remove(LEGACY_DISABLE_FRAME_DROP_PREF_STRING)
                    .putString(FRAME_PACING_PREF_STRING, legacyNeverDropFrames ? "balanced" : "latency")
                    .apply();
        }

        String str = prefs.getString(FRAME_PACING_PREF_STRING, DEFAULT_FRAME_PACING);
        if (str.equals("latency")) {
            return FRAME_PACING_MIN_LATENCY;
        }
        else if (str.equals("balanced")) {
            return FRAME_PACING_BALANCED;
        }
        else if (str.equals("cap-fps")) {
            return FRAME_PACING_CAP_FPS;
        }
        else if (str.equals("smoothness")) {
            return FRAME_PACING_MAX_SMOOTHNESS;
        }
        else if (str.equals("ultra-low-latency")) {
            return FRAME_PACING_ULTRA_LOW_LATENCY;
        }
        else if (str.equals("raw")) {
            return FRAME_PACING_RAW;
        }
        else {
            // Should never get here
            return FRAME_PACING_MIN_LATENCY;
        }
    }

    private static AnalogStickForScrolling getAnalogStickForScrollingValue(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);

        String str = prefs.getString(ANALOG_SCROLLING_PREF_STRING, DEFAULT_ANALOG_STICK_FOR_SCROLLING);
        if (str.equals("right")) {
            return AnalogStickForScrolling.RIGHT;
        }
        else if (str.equals("left")) {
            return AnalogStickForScrolling.LEFT;
        }
        else {
            return AnalogStickForScrolling.NONE;
        }
    }

    public static void resetStreamingSettings(Context context) {
        // We consider resolution, FPS, bitrate, HDR, and video format as "streaming settings" here
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit()
                .remove(BITRATE_PREF_STRING)
                .remove(BITRATE_PREF_OLD_STRING)
                .remove(LEGACY_RES_FPS_PREF_STRING)
                .remove(RESOLUTION_PREF_STRING)
                .remove(FPS_PREF_STRING)
                .remove(VIDEO_FORMAT_PREF_STRING)
                .remove(ENABLE_HDR_PREF_STRING)
                .remove(UNLOCK_FPS_STRING)
                .remove(FULL_RANGE_PREF_STRING)
                .remove(ASYNC_VIDEO_DECODER_PREF_STRING)
                .remove(VIDEO_UPSCALER_PREF_STRING)
                .remove(VIDEO_DEBANDING_PREF_STRING)
                .remove(VIDEO_FAKE_HDR_PREF_STRING)
                .apply();
    }

    public static void completeLanguagePreferenceMigration(Context context) {
        // Put our language option back to default which tells us that we've already migrated it
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().putString(LANGUAGE_PREF_STRING, DEFAULT_LANGUAGE).apply();
    }

    public static boolean isShieldAtvFirmwareWithBrokenHdr() {
        // This particular Shield TV firmware crashes when using HDR
        // https://www.nvidia.com/en-us/geforce/forums/notifications/comment/155192/
        return Build.MANUFACTURER.equalsIgnoreCase("NVIDIA") &&
                Build.FINGERPRINT.contains("PPR1.180610.011/4079208_2235.1395");
    }

    public static PreferenceConfiguration readPreferences(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        PreferenceConfiguration config = new PreferenceConfiguration();

        // Migrate legacy preferences to the new locations
        if (prefs.contains(LEGACY_ENABLE_51_SURROUND_PREF_STRING)) {
            if (prefs.getBoolean(LEGACY_ENABLE_51_SURROUND_PREF_STRING, false)) {
                prefs.edit()
                        .remove(LEGACY_ENABLE_51_SURROUND_PREF_STRING)
                        .putString(AUDIO_CONFIG_PREF_STRING, "51")
                        .apply();
            }
        }

        String str = prefs.getString(LEGACY_RES_FPS_PREF_STRING, null);
        if (str != null) {
            if (str.equals("360p30")) {
                config.width = 640;
                config.height = 360;
                config.fps = 30;
            }
            else if (str.equals("360p60")) {
                config.width = 640;
                config.height = 360;
                config.fps = 60;
            }
            else if (str.equals("720p30")) {
                config.width = 1280;
                config.height = 720;
                config.fps = 30;
            }
            else if (str.equals("720p60")) {
                config.width = 1280;
                config.height = 720;
                config.fps = 60;
            }
            else if (str.equals("1080p30")) {
                config.width = 1920;
                config.height = 1080;
                config.fps = 30;
            }
            else if (str.equals("1080p60")) {
                config.width = 1920;
                config.height = 1080;
                config.fps = 60;
            }
            else if (str.equals("4K30")) {
                config.width = 3840;
                config.height = 2160;
                config.fps = 30;
            }
            else if (str.equals("4K60")) {
                config.width = 3840;
                config.height = 2160;
                config.fps = 60;
            }
            else {
                // Should never get here
                config.width = 1280;
                config.height = 720;
                config.fps = 60;
            }

            prefs.edit()
                    .remove(LEGACY_RES_FPS_PREF_STRING)
                    .putString(RESOLUTION_PREF_STRING, getResolutionString(config.width, config.height))
                    .putString(FPS_PREF_STRING, ""+config.fps)
                    .apply();
        }
        else {
            // Use the new preference location
            String resStr = prefs.getString(RESOLUTION_PREF_STRING, PreferenceConfiguration.DEFAULT_RESOLUTION);

            // Convert legacy resolution strings to the new style
            if (!resStr.contains("x")) {
                resStr = PreferenceConfiguration.convertFromLegacyResolutionString(resStr);
                prefs.edit().putString(RESOLUTION_PREF_STRING, resStr).apply();
            }

            config.width = PreferenceConfiguration.getWidthFromResolutionString(resStr);
            config.height = PreferenceConfiguration.getHeightFromResolutionString(resStr);
            config.fps = Integer.parseInt(prefs.getString(FPS_PREF_STRING, PreferenceConfiguration.DEFAULT_FPS));
        }

        if (!prefs.contains(SMALL_ICONS_PREF_STRING)) {
            // We need to write small icon mode's default to disk for the settings page to display
            // the current state of the option properly
            prefs.edit().putBoolean(SMALL_ICONS_PREF_STRING, getDefaultSmallMode(context)).apply();
        }

        if (!prefs.contains(GAMEPAD_MOTION_SENSORS_PREF_STRING) && Build.VERSION.SDK_INT == Build.VERSION_CODES.S) {
            // Android 12 has a nasty bug that causes crashes when the app touches the InputDevice's
            // associated InputDeviceSensorManager (just calling getSensorManager() is enough).
            // As a workaround, we will override the default value for the gamepad motion sensor
            // option to disabled on Android 12 to reduce the impact of this bug.
            // https://cs.android.com/android/_/android/platform/frameworks/base/+/8970010a5e9f3dc5c069f56b4147552accfcbbeb
            prefs.edit().putBoolean(GAMEPAD_MOTION_SENSORS_PREF_STRING, false).apply();
        }

        // This must happen after the preferences migration to ensure the preferences are populated
        config.bitrate = prefs.getInt(BITRATE_PREF_STRING, prefs.getInt(BITRATE_PREF_OLD_STRING, 0) * 1000);
        if (config.bitrate == 0) {
            config.bitrate = getDefaultBitrate(context);
        }

        String audioConfig = prefs.getString(AUDIO_CONFIG_PREF_STRING, DEFAULT_AUDIO_CONFIG);
        if (audioConfig.equals("71")) {
            config.audioConfiguration = MoonBridge.AUDIO_CONFIGURATION_71_SURROUND;
        }
        else if (audioConfig.equals("51")) {
            config.audioConfiguration = MoonBridge.AUDIO_CONFIGURATION_51_SURROUND;
        }
        else /* if (audioConfig.equals("2")) */ {
            config.audioConfiguration = MoonBridge.AUDIO_CONFIGURATION_STEREO;
        }

        String rawAudioBackend = prefs.getString(AUDIO_BACKEND_PREF_STRING, DEFAULT_AUDIO_BACKEND);
        if (AUDIO_BACKEND_AUDIOTRACK.equals(rawAudioBackend)) {
            config.audioBackend = AUDIO_BACKEND_AUDIOTRACK;
        } else {
            config.audioBackend = AUDIO_BACKEND_OBOE;
            if (!AUDIO_BACKEND_OBOE.equals(rawAudioBackend)) {
                prefs.edit().putString(AUDIO_BACKEND_PREF_STRING, AUDIO_BACKEND_OBOE).apply();
            }
        }
        config.videoFormat = getVideoFormatValue(context);
        config.framePacing = getFramePacingValue(context);

        config.analogStickForScrolling = getAnalogStickForScrollingValue(context);

        config.deadzonePercentage = prefs.getInt(DEADZONE_PREF_STRING, DEFAULT_DEADZONE);

        config.oscOpacity = prefs.getInt(OSC_OPACITY_PREF_STRING, DEFAULT_OPACITY);

        config.language = prefs.getString(LANGUAGE_PREF_STRING, DEFAULT_LANGUAGE);
        String rawThemeMode = prefs.getString(THEME_MODE_PREF_STRING, DEFAULT_THEME_MODE);
        if ("amoled".equals(rawThemeMode)) {
            config.themeMode = "zenith";
            config.pureBlackTheme = true;
            prefs.edit()
                    .putString(THEME_MODE_PREF_STRING, "zenith")
                    .putBoolean(PURE_BLACK_THEME_PREF_STRING, true)
                    .apply();
        } else if ("dynamic_amoled".equals(rawThemeMode)) {
            config.themeMode = "dynamic";
            config.pureBlackTheme = true;
            prefs.edit()
                    .putString(THEME_MODE_PREF_STRING, "dynamic")
                    .putBoolean(PURE_BLACK_THEME_PREF_STRING, true)
                    .apply();
        } else {
            config.themeMode = rawThemeMode;
            config.pureBlackTheme = prefs.getBoolean(PURE_BLACK_THEME_PREF_STRING, DEFAULT_PURE_BLACK_THEME);
        }

        config.uiStyle = prefs.getString(UI_STYLE_PREF_STRING, DEFAULT_UI_STYLE);
        config.settingsNavStyle = prefs.getString(SETTINGS_NAV_STYLE_PREF_STRING, DEFAULT_SETTINGS_NAV_STYLE);
        config.liquidGlassStyle = prefs.getString(LIQUID_GLASS_STYLE_PREF_STRING, DEFAULT_LIQUID_GLASS_STYLE);
        config.glassBlurDp = prefs.getInt(GLASS_BLUR_PREF_STRING, DEFAULT_GLASS_BLUR);
        config.glassRefractionAmountDp = prefs.getInt(GLASS_REFRACTION_AMOUNT_PREF_STRING, DEFAULT_GLASS_REFRACTION_AMOUNT);
        config.glassRefractionHeightDp = prefs.getInt(GLASS_REFRACTION_HEIGHT_PREF_STRING, DEFAULT_GLASS_REFRACTION_HEIGHT);
        config.glassChromaticAberration = prefs.getBoolean(GLASS_CHROMATIC_ABERRATION_PREF_STRING, DEFAULT_GLASS_CHROMATIC_ABERRATION);
        config.glassDepthEffect = prefs.getBoolean(GLASS_DEPTH_EFFECT_PREF_STRING, DEFAULT_GLASS_DEPTH_EFFECT);
        config.glassSurfaceOpacity = prefs.getInt(GLASS_SURFACE_OPACITY_PREF_STRING, DEFAULT_GLASS_SURFACE_OPACITY);
        config.glassHighlightIntensity = prefs.getInt(GLASS_HIGHLIGHT_INTENSITY_PREF_STRING, DEFAULT_GLASS_HIGHLIGHT_INTENSITY);
        config.glassVibrancy = prefs.getBoolean(GLASS_VIBRANCY_PREF_STRING, DEFAULT_GLASS_VIBRANCY);
        config.uiBackgroundSource = prefs.getString(UI_BACKGROUND_SOURCE_PREF_STRING, DEFAULT_UI_BACKGROUND_SOURCE);
        config.uiBackgroundTintMode = prefs.getString(UI_BACKGROUND_TINT_MODE_PREF_STRING, DEFAULT_UI_BACKGROUND_TINT_MODE);
        config.uiBackgroundTintOpacity = prefs.getInt(UI_BACKGROUND_TINT_OPACITY_PREF_STRING, DEFAULT_UI_BACKGROUND_TINT_OPACITY);
        config.uiBackgroundBlur = prefs.getInt(UI_BACKGROUND_BLUR_PREF_STRING, DEFAULT_UI_BACKGROUND_BLUR);

        // Checkbox preferences
        config.disableWarnings = prefs.getBoolean(DISABLE_TOASTS_PREF_STRING, DEFAULT_DISABLE_TOASTS);
        config.enableSops = prefs.getBoolean(SOPS_PREF_STRING, DEFAULT_SOPS);
        config.stretchVideo = prefs.getBoolean(STRETCH_PREF_STRING, DEFAULT_STRETCH);
        config.sensorLandscape = prefs.getBoolean(SENSOR_LANDSCAPE_PREF_STRING, DEFAULT_SENSOR_LANDSCAPE);
        config.playHostAudio = prefs.getBoolean(HOST_AUDIO_PREF_STRING, DEFAULT_HOST_AUDIO);
        config.playClientAudio = prefs.getBoolean(CLIENT_AUDIO_PREF_STRING, DEFAULT_CLIENT_AUDIO);
        config.smallIconMode = prefs.getBoolean(SMALL_ICONS_PREF_STRING, getDefaultSmallMode(context));
        config.multiController = prefs.getBoolean(MULTI_CONTROLLER_PREF_STRING, DEFAULT_MULTI_CONTROLLER);
        config.usbDriver = prefs.getBoolean(USB_DRIVER_PREF_SRING, DEFAULT_USB_DRIVER);
        config.onscreenController = prefs.getBoolean(ONSCREEN_CONTROLLER_PREF_STRING, ONSCREEN_CONTROLLER_DEFAULT);
        config.onlyL3R3 = prefs.getBoolean(ONLY_L3_R3_PREF_STRING, ONLY_L3_R3_DEFAULT);
        config.showGuideButton = prefs.getBoolean(SHOW_GUIDE_BUTTON_PREF_STRING, SHOW_GUIDE_BUTTON_DEFAULT);
        config.enableHdr = prefs.getBoolean(ENABLE_HDR_PREF_STRING, DEFAULT_ENABLE_HDR) && !isShieldAtvFirmwareWithBrokenHdr();
        config.enablePip = prefs.getBoolean(ENABLE_PIP_PREF_STRING, DEFAULT_ENABLE_PIP);
        config.pipControls = prefs.getString(PIP_CONTROLS_PREF_STRING, DEFAULT_PIP_CONTROLS);
        config.enablePerfOverlay = prefs.getBoolean(ENABLE_PERF_OVERLAY_STRING, DEFAULT_ENABLE_PERF_OVERLAY);
        config.perfOverlayStyle = prefs.getString(PERF_OVERLAY_STYLE_PREF_STRING, DEFAULT_PERF_OVERLAY_STYLE);
        config.enableAdpf = prefs.getBoolean(ENABLE_ADPF_PREF_STRING, DEFAULT_ENABLE_ADPF);
        config.snappyInput = prefs.getBoolean(SNAPPY_INPUT_PREF_STRING, DEFAULT_SNAPPY_INPUT);
        config.enableAsyncVideoDecoder = prefs.getBoolean(ASYNC_VIDEO_DECODER_PREF_STRING, DEFAULT_ASYNC_VIDEO_DECODER);
        config.videoUpscaler = prefs.getString(VIDEO_UPSCALER_PREF_STRING, DEFAULT_VIDEO_UPSCALER);
        config.videoSharpness = prefs.getInt(VIDEO_SHARPNESS_PREF_STRING, DEFAULT_VIDEO_SHARPNESS);
        config.videoDebanding = prefs.getBoolean(VIDEO_DEBANDING_PREF_STRING, DEFAULT_VIDEO_DEBANDING);
        config.videoFakeHdr = prefs.getBoolean(VIDEO_FAKE_HDR_PREF_STRING, DEFAULT_VIDEO_FAKE_HDR);
        config.bindAllUsb = prefs.getBoolean(BIND_ALL_USB_STRING, DEFAULT_BIND_ALL_USB);
        config.mouseEmulation = prefs.getBoolean(MOUSE_EMULATION_STRING, DEFAULT_MOUSE_EMULATION);
        config.mouseNavButtons = prefs.getBoolean(MOUSE_NAV_BUTTONS_STRING, DEFAULT_MOUSE_NAV_BUTTONS);
        config.smartKeyboard = prefs.getBoolean(SMART_KEYBOARD_PREF_STRING, DEFAULT_SMART_KEYBOARD);
        config.hostKeyboardLayout = prefs.getString(HOST_KEYBOARD_LAYOUT_PREF_STRING, DEFAULT_HOST_KEYBOARD_LAYOUT);
        config.unlockFps = prefs.getBoolean(UNLOCK_FPS_STRING, DEFAULT_UNLOCK_FPS);
        config.vibrateOsc = prefs.getBoolean(VIBRATE_OSC_PREF_STRING, DEFAULT_VIBRATE_OSC);
        config.vibrateFallbackToDevice = prefs.getBoolean(VIBRATE_FALLBACK_PREF_STRING, DEFAULT_VIBRATE_FALLBACK);
        config.vibrateFallbackToDeviceStrength = prefs.getInt(VIBRATE_FALLBACK_STRENGTH_PREF_STRING, DEFAULT_VIBRATE_FALLBACK_STRENGTH);
        config.flipFaceButtons = prefs.getBoolean(FLIP_FACE_BUTTONS_PREF_STRING, DEFAULT_FLIP_FACE_BUTTONS);
        config.nativeTouchLongPress = prefs.getBoolean(NATIVE_TOUCH_LONG_PRESS_PREF_STRING, DEFAULT_NATIVE_TOUCH_LONG_PRESS);
        config.nativeTouchLongPressDuration = Integer.parseInt(prefs.getString(NATIVE_TOUCH_LONG_PRESS_DURATION_PREF_STRING, String.valueOf(DEFAULT_NATIVE_TOUCH_LONG_PRESS_DURATION)));
        config.touchscreenTrackpad = prefs.getBoolean(TOUCHSCREEN_TRACKPAD_PREF_STRING, DEFAULT_TOUCHSCREEN_TRACKPAD);
        config.pinchToZoom = prefs.getBoolean(PINCH_TO_ZOOM_PREF_STRING, DEFAULT_PINCH_TO_ZOOM);
        config.inertialScroll = prefs.getBoolean(INERTIAL_SCROLL_PREF_STRING, DEFAULT_INERTIAL_SCROLL);
        config.touchMouseSpeedTenths = prefs.getInt(TOUCH_MOUSE_SPEED_PREF_STRING, DEFAULT_MOUSE_SPEED_TENTHS);
        config.physicalMouseSpeedTenths = prefs.getInt(PHYSICAL_MOUSE_SPEED_PREF_STRING, DEFAULT_MOUSE_SPEED_TENTHS);
        config.gamepadMouseSpeedTenths = prefs.getInt(GAMEPAD_MOUSE_SPEED_PREF_STRING, DEFAULT_MOUSE_SPEED_TENTHS);
        config.enableLatencyToast = prefs.getBoolean(LATENCY_TOAST_PREF_STRING, DEFAULT_LATENCY_TOAST);
        config.absoluteMouseMode = prefs.getBoolean(ABSOLUTE_MOUSE_MODE_PREF_STRING, DEFAULT_ABSOLUTE_MOUSE_MODE);
        config.enableAudioFx = AUDIO_BACKEND_AUDIOTRACK.equals(config.audioBackend) &&
                prefs.getBoolean(ENABLE_AUDIO_FX_PREF_STRING, DEFAULT_ENABLE_AUDIO_FX);
        config.reduceRefreshRate = prefs.getBoolean(REDUCE_REFRESH_RATE_PREF_STRING, DEFAULT_REDUCE_REFRESH_RATE);
        config.fullRange = prefs.getBoolean(FULL_RANGE_PREF_STRING, DEFAULT_FULL_RANGE);
        config.gamepadTouchpadAsMouse = prefs.getBoolean(GAMEPAD_TOUCHPAD_AS_MOUSE_PREF_STRING, DEFAULT_GAMEPAD_TOUCHPAD_AS_MOUSE);
        config.gamepadMotionSensors = prefs.getBoolean(GAMEPAD_MOTION_SENSORS_PREF_STRING, DEFAULT_GAMEPAD_MOTION_SENSORS);
        config.gamepadMotionSensorsFallbackToDevice = prefs.getBoolean(GAMEPAD_MOTION_FALLBACK_PREF_STRING, DEFAULT_GAMEPAD_MOTION_FALLBACK);

        return config;
    }
}
