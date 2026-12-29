package com.limelight.binding.audio;

import android.content.Context;
import android.content.Intent;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiofx.AudioEffect;
import android.os.Build;

import com.limelight.LimeLog;
import com.limelight.nvstream.av.audio.AudioRenderer;
import com.limelight.nvstream.jni.MoonBridge;

/**
 * Native low-latency audio renderer backed by Google Oboe (AAudio MMAP / Exclusive with
 * OpenSL ES fallback, LatencyTuner, Bluetooth A2DP jitter-tolerant mode, and automatic
 * audio device disconnect/routing recovery).
 */
public class OboeAudioRenderer implements AudioRenderer {

    private static volatile boolean nativeLoaded;
    private static volatile boolean nativeLoadAttempted;

    private final Context context;
    private final boolean enableAudioFx;

    private volatile long nativeHandle = 0L;
    private volatile boolean bluetoothRouteActive = false;
    private int audioSessionId = -1;
    private AudioManager audioManager;
    private AudioDeviceCallback audioDeviceCallback;

    public OboeAudioRenderer(Context context, boolean enableAudioFx) {
        this.context = context != null ? context.getApplicationContext() : null;
        this.enableAudioFx = enableAudioFx;
    }

    public static boolean isNativeAvailable() {
        if (!nativeLoadAttempted) {
            synchronized (OboeAudioRenderer.class) {
                if (!nativeLoadAttempted) {
                    nativeLoadAttempted = true;
                    try {
                        System.loadLibrary("zenith_audio");
                        nativeLoaded = true;
                    } catch (Throwable t) {
                        nativeLoaded = false;
                        LimeLog.warning("Failed to load libzenith_audio.so; will use AudioTrack fallback: " + t.getMessage());
                    }
                }
            }
        }
        return nativeLoaded;
    }

    public static boolean isMMapSupported() {
        if (!isNativeAvailable()) {
            return false;
        }
        try {
            return nativeIsMMapSupported();
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean detectBluetoothOutputRoute() {
        return AudioRouteHelper.isBluetoothOutputActive(context);
    }

    private void registerRouteMonitor() {
        if (context == null || audioDeviceCallback != null) {
            return;
        }
        audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (audioManager == null) {
            return;
        }
        audioDeviceCallback = new AudioDeviceCallback() {
            @Override
            public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
                refreshBluetoothRouteAsync();
            }

            @Override
            public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
                refreshBluetoothRouteAsync();
            }
        };
        try {
            audioManager.registerAudioDeviceCallback(audioDeviceCallback, null);
        } catch (Throwable t) {
            LimeLog.warning("Failed to register AudioDeviceCallback: " + t.getMessage());
            audioDeviceCallback = null;
        }
    }

    private void unregisterRouteMonitor() {
        if (audioManager != null && audioDeviceCallback != null) {
            try {
                audioManager.unregisterAudioDeviceCallback(audioDeviceCallback);
            } catch (Throwable ignored) {
            }
        }
        audioDeviceCallback = null;
    }

    private void refreshBluetoothRouteAsync() {
        final long handle = nativeHandle;
        if (handle == 0L) {
            return;
        }
        final boolean isBt = detectBluetoothOutputRoute();
        if (isBt == bluetoothRouteActive) {
            return;
        }
        bluetoothRouteActive = isBt;
        new Thread(new Runnable() {
            @Override
            public void run() {
                if (nativeHandle == handle && handle != 0L) {
                    nativeSetBluetoothRoute(handle, isBt);
                }
            }
        }, "OboeRouteSwitch").start();
    }

    public String getDiagnosticsSummary() {
        long handle = nativeHandle;
        if (handle == 0L || !isNativeAvailable()) {
            return "inactive";
        }
        try {
            return nativeGetDiagnostics(handle);
        } catch (Throwable t) {
            return "unavailable";
        }
    }

    @Override
    public int setup(MoonBridge.AudioConfiguration audioConfiguration, int sampleRate, int samplesPerFrame) {
        if (!isNativeAvailable()) {
            return -10;
        }
        if (audioConfiguration == null || audioConfiguration.channelCount <= 0) {
            return -1;
        }

        switch (audioConfiguration.channelCount) {
            case 2:
            case 4:
            case 6:
            case 8:
                break;
            default:
                LimeLog.severe("OboeAudioRenderer: unhandled channel count " + audioConfiguration.channelCount);
                return -1;
        }

        boolean isBt = detectBluetoothOutputRoute();
        this.bluetoothRouteActive = isBt;

        long handle = nativeCreateAndOpen(
                sampleRate,
                audioConfiguration.channelCount,
                samplesPerFrame,
                enableAudioFx,
                isBt,
                Build.VERSION.SDK_INT);
        if (handle == 0L) {
            LimeLog.warning("OboeAudioRenderer: nativeCreateAndOpen failed");
            return -2;
        }

        this.nativeHandle = handle;
        this.audioSessionId = nativeGetSessionId(handle);
        registerRouteMonitor();
        LimeLog.info("OboeAudioRenderer ready: " + nativeGetDiagnostics(handle));
        return 0;
    }

    @Override
    public void start() {
        long handle = nativeHandle;
        if (handle == 0L) {
            return;
        }

        int err = nativeStart(handle);
        if (err != 0) {
            LimeLog.warning("OboeAudioRenderer: nativeStart returned " + err);
        }

        if (enableAudioFx && context != null && audioSessionId > 0) {
            Intent i = new Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION);
            i.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId);
            i.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.getPackageName());
            i.putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_GAME);
            context.sendBroadcast(i);
        }
    }

    @Override
    public void playDecodedAudio(short[] audioData) {
        long handle = nativeHandle;
        if (handle == 0L || audioData == null || audioData.length == 0) {
            return;
        }
        int pendingLimitMs = bluetoothRouteActive ? 120 : 40;
        if (MoonBridge.getPendingAudioDuration() < pendingLimitMs) {
            nativeWrite(handle, audioData, audioData.length);
        } else {
            LimeLog.info("OboeAudioRenderer: dropping backlog (" + MoonBridge.getPendingAudioDuration() + " ms pending)");
        }
    }

    @Override
    public void stop() {
        long handle = nativeHandle;
        if (handle != 0L) {
            nativeStop(handle);
        }

        if (enableAudioFx && context != null && audioSessionId > 0) {
            Intent i = new Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION);
            i.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId);
            i.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.getPackageName());
            context.sendBroadcast(i);
        }
    }

    @Override
    public void cleanup() {
        unregisterRouteMonitor();
        long handle = nativeHandle;
        nativeHandle = 0L;
        audioSessionId = -1;
        if (handle != 0L) {
            nativeCleanup(handle);
        }
    }

    private static native long nativeCreateAndOpen(
            int sampleRate, int channelCount, int samplesPerFrame,
            boolean enableAudioFx, boolean bluetoothRoute, int sdkInt);

    private static native void nativeSetBluetoothRoute(long handle, boolean bluetoothRoute);

    private static native int nativeStart(long handle);

    private static native void nativeStop(long handle);

    private static native void nativeWrite(long handle, short[] audioData, int length);

    private static native void nativeCleanup(long handle);

    private static native int nativeGetSessionId(long handle);

    private static native String nativeGetDiagnostics(long handle);

    private static native boolean nativeIsMMapSupported();
}
