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

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.ReentrantReadWriteLock;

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
    private final ReentrantReadWriteLock handleLock = new ReentrantReadWriteLock();
    private final ExecutorService routeExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "OboeRouteSwitch");
        t.setDaemon(true);
        return t;
    });

    private volatile long nativeHandle = 0L;
    private volatile boolean bluetoothRouteActive = false;
    private volatile boolean audioFxSessionOpen = false;
    private int audioSessionId = -1;
    private AudioManager audioManager;
    private AudioDeviceCallback audioDeviceCallback;
    private Object communicationDeviceListener;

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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && communicationDeviceListener == null) {
            try {
                AudioManager.OnCommunicationDeviceChangedListener listener = device -> refreshBluetoothRouteAsync();
                audioManager.addOnCommunicationDeviceChangedListener(routeExecutor, listener);
                communicationDeviceListener = listener;
            } catch (Throwable ignored) {
            }
        }
    }

    private void unregisterRouteMonitor() {
        if (audioManager != null && audioDeviceCallback != null) {
            try {
                audioManager.unregisterAudioDeviceCallback(audioDeviceCallback);
            } catch (Throwable ignored) {
            }
        }
        if (audioManager != null && communicationDeviceListener != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                audioManager.removeOnCommunicationDeviceChangedListener(
                        (AudioManager.OnCommunicationDeviceChangedListener) communicationDeviceListener);
            } catch (Throwable ignored) {
            }
        }
        audioDeviceCallback = null;
        communicationDeviceListener = null;
    }

    private void updateAudioFxSessionBroadcast(int newSessionId) {
        if (!enableAudioFx || context == null || !audioFxSessionOpen) {
            return;
        }
        if (newSessionId == audioSessionId) {
            return;
        }
        if (audioSessionId > 0) {
            Intent closeIntent = new Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION);
            closeIntent.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId);
            closeIntent.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.getPackageName());
            context.sendBroadcast(closeIntent);
        }
        audioSessionId = newSessionId;
        if (audioSessionId > 0) {
            Intent openIntent = new Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION);
            openIntent.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId);
            openIntent.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.getPackageName());
            openIntent.putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_GAME);
            context.sendBroadcast(openIntent);
        }
    }

    private void refreshBluetoothRouteAsync() {
        if (nativeHandle == 0L) {
            return;
        }
        final boolean isBt = detectBluetoothOutputRoute();
        if (isBt == bluetoothRouteActive) {
            return;
        }
        bluetoothRouteActive = isBt;
        try {
            routeExecutor.execute(() -> {
                handleLock.readLock().lock();
                try {
                    long handle = nativeHandle;
                    if (handle != 0L) {
                        nativeSetBluetoothRoute(handle, isBt);
                        int updatedSessionId = nativeGetSessionId(handle);
                        updateAudioFxSessionBroadcast(updatedSessionId);
                    }
                } finally {
                    handleLock.readLock().unlock();
                }
            });
        } catch (Throwable ignored) {
        }
    }

    public String getDiagnosticsSummary() {
        if (!isNativeAvailable()) {
            return "inactive";
        }
        handleLock.readLock().lock();
        try {
            long handle = nativeHandle;
            if (handle == 0L) {
                return "inactive";
            }
            return nativeGetDiagnostics(handle);
        } catch (Throwable t) {
            return "unavailable";
        } finally {
            handleLock.readLock().unlock();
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
        handleLock.readLock().lock();
        try {
            long handle = nativeHandle;
            if (handle == 0L) {
                return;
            }

            int err = nativeStart(handle);
            if (err != 0) {
                LimeLog.warning("OboeAudioRenderer: nativeStart returned " + err);
            }
            audioSessionId = nativeGetSessionId(handle);
        } finally {
            handleLock.readLock().unlock();
        }

        if (enableAudioFx && context != null && audioSessionId > 0) {
            audioFxSessionOpen = true;
            Intent i = new Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION);
            i.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId);
            i.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.getPackageName());
            i.putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_GAME);
            context.sendBroadcast(i);
        }
    }

    @Override
    public void playDecodedAudio(short[] audioData) {
        if (audioData == null || audioData.length == 0) {
            return;
        }
        handleLock.readLock().lock();
        try {
            long handle = nativeHandle;
            if (handle != 0L) {
                // Native SPSC ring buffer manages exact queued duration and clock-drift trimming lock-free.
                nativeWrite(handle, audioData, audioData.length);
            }
        } finally {
            handleLock.readLock().unlock();
        }
    }

    @Override
    public void stop() {
        handleLock.readLock().lock();
        try {
            long handle = nativeHandle;
            if (handle != 0L) {
                nativeStop(handle);
            }
        } finally {
            handleLock.readLock().unlock();
        }

        audioFxSessionOpen = false;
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
        audioFxSessionOpen = false;
        handleLock.writeLock().lock();
        try {
            long handle = nativeHandle;
            nativeHandle = 0L;
            audioSessionId = -1;
            if (handle != 0L) {
                nativeCleanup(handle);
            }
        } finally {
            handleLock.writeLock().unlock();
        }
        routeExecutor.shutdownNow();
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
