package com.limelight.binding.audio;

import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.audiofx.AudioEffect;
import android.os.Build;

import com.limelight.LimeLog;
import com.limelight.nvstream.av.audio.AudioRenderer;
import com.limelight.nvstream.jni.MoonBridge;

public class AndroidAudioRenderer implements AudioRenderer {

    private final Context context;
    private final boolean enableAudioFx;
    private final Object trackLock = new Object();

    private AudioTrack track;
    private volatile boolean bluetoothRouteActive;
    private int savedChannelCount;
    private int savedChannelConfig;
    private int savedSampleRate;
    private int savedSamplesPerFrame;
    private AudioManager audioManager;
    private AudioDeviceCallback audioDeviceCallback;

    public AndroidAudioRenderer(Context context, boolean enableAudioFx) {
        this.context = context != null ? context.getApplicationContext() : null;
        this.enableAudioFx = enableAudioFx;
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
                refreshBluetoothRoute();
            }

            @Override
            public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
                refreshBluetoothRoute();
            }
        };
        try {
            audioManager.registerAudioDeviceCallback(audioDeviceCallback, null);
        } catch (Throwable ignored) {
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

    private void refreshBluetoothRoute() {
        boolean isBt = AudioRouteHelper.isBluetoothOutputActive(context);
        if (isBt == bluetoothRouteActive) {
            return;
        }
        bluetoothRouteActive = isBt;
        synchronized (trackLock) {
            if (track == null || savedSampleRate <= 0) {
                return;
            }
            AudioTrack oldTrack = track;
            track = null;
            try {
                oldTrack.pause();
                oldTrack.flush();
                oldTrack.release();
            } catch (Exception ignored) {
            }
            openTrackLocked(savedChannelCount, savedChannelConfig, savedSampleRate, savedSamplesPerFrame);
        }
    }

    private AudioTrack createAudioTrack(int channelConfig, int sampleRate, int bufferSize, boolean lowLatency) {
        AudioAttributes.Builder attributesBuilder = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME);
        AudioFormat format = new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(channelConfig)
                .build();

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            // Use FLAG_LOW_LATENCY on L through N
            if (lowLatency) {
                attributesBuilder.setFlags(AudioAttributes.FLAG_LOW_LATENCY);
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioTrack.Builder trackBuilder = new AudioTrack.Builder()
                    .setAudioFormat(format)
                    .setAudioAttributes(attributesBuilder.build())
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(bufferSize);

            // Use PERFORMANCE_MODE_LOW_LATENCY on O and later
            if (lowLatency) {
                trackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY);
            }

            return trackBuilder.build();
        }
        else {
            return new AudioTrack(attributesBuilder.build(),
                    format,
                    bufferSize,
                    AudioTrack.MODE_STREAM,
                    AudioManager.AUDIO_SESSION_ID_GENERATE);
        }
    }

    @Override
    public int setup(MoonBridge.AudioConfiguration audioConfiguration, int sampleRate, int samplesPerFrame) {
        int channelConfig;
        int bytesPerFrame;

        switch (audioConfiguration.channelCount)
        {
            case 2:
                channelConfig = AudioFormat.CHANNEL_OUT_STEREO;
                break;
            case 4:
                channelConfig = AudioFormat.CHANNEL_OUT_QUAD;
                break;
            case 6:
                channelConfig = AudioFormat.CHANNEL_OUT_5POINT1;
                break;
            case 8:
                // AudioFormat.CHANNEL_OUT_7POINT1_SURROUND isn't available until Android 6.0,
                // yet the CHANNEL_OUT_SIDE_LEFT and CHANNEL_OUT_SIDE_RIGHT constants were added
                // in 5.0, so just hardcode the constant so we can work on Lollipop.
                channelConfig = 0x000018fc; // AudioFormat.CHANNEL_OUT_7POINT1_SURROUND
                break;
            default:
                LimeLog.severe("Decoder returned unhandled channel count");
                return -1;
        }

        LimeLog.info("Audio channel config: "+String.format("0x%X", channelConfig));

        this.savedChannelCount = audioConfiguration.channelCount;
        this.savedChannelConfig = channelConfig;
        this.savedSampleRate = sampleRate;
        this.savedSamplesPerFrame = samplesPerFrame;
        this.bluetoothRouteActive = AudioRouteHelper.isBluetoothOutputActive(context);

        synchronized (trackLock) {
            int res = openTrackLocked(savedChannelCount, savedChannelConfig, savedSampleRate, savedSamplesPerFrame);
            if (res != 0) {
                return res;
            }
        }

        registerRouteMonitor();
        return 0;
    }

    private int openTrackLocked(int channelCount, int channelConfig, int sampleRate, int samplesPerFrame) {
        int bytesPerPacket = channelCount * samplesPerFrame * 2;
        int bytesPerSecond = sampleRate * channelCount * 2;

        // On Bluetooth A2DP / BLE Audio routes, skip low-latency and tiny 2-frame
        // buffers to avoid periodic wireless buffer underruns. Compute the BT floor
        // from sample rate (~80 ms) rather than bytesPerPacket * 16 (which scales to 320 ms on 20 ms packets).
        for (int i = 0; i < 4; i++) {
            boolean lowLatency;
            int bufferSize;

            switch (i) {
                case 0:
                case 1:
                    lowLatency = true;
                    break;
                case 2:
                case 3:
                    lowLatency = false;
                    break;
                default:
                    throw new IllegalStateException();
            }

            if (bluetoothRouteActive && (lowLatency || i == 2)) {
                continue;
            }

            switch (i) {
                case 0:
                case 2:
                    bufferSize = bytesPerPacket * 2;
                    break;

                case 1:
                case 3:
                    int minBuf = AudioTrack.getMinBufferSize(sampleRate,
                            channelConfig,
                            AudioFormat.ENCODING_PCM_16BIT);
                    if (bluetoothRouteActive) {
                        int btFloor80Ms = (int) ((bytesPerSecond * 80L) / 1000L);
                        bufferSize = Math.max(minBuf * 2, btFloor80Ms);
                    } else {
                        bufferSize = Math.max(minBuf, bytesPerPacket * 2);
                    }

                    // Round to next packet boundary
                    bufferSize = (((bufferSize + (bytesPerPacket - 1)) / bytesPerPacket) * bytesPerPacket);
                    break;
                default:
                    throw new IllegalStateException();
            }

            if (AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC) != sampleRate && lowLatency) {
                continue;
            }

            if (enableAudioFx && lowLatency) {
                continue;
            }

            try {
                track = createAudioTrack(channelConfig, sampleRate, bufferSize, lowLatency);
                track.play();

                LimeLog.info("Audio track configuration: " + bufferSize + " lowLatency=" + lowLatency + " bt=" + bluetoothRouteActive);
                break;
            } catch (Exception e) {
                e.printStackTrace();
                try {
                    if (track != null) {
                        track.release();
                        track = null;
                    }
                } catch (Exception ignored) {}
            }
        }

        return track != null ? 0 : -2;
    }

    @Override
    public void playDecodedAudio(short[] audioData) {
        if (audioData == null || audioData.length == 0) {
            return;
        }
        int pendingLimitMs = bluetoothRouteActive ? 120 : 40;
        if (MoonBridge.getPendingAudioDuration() < pendingLimitMs) {
            synchronized (trackLock) {
                if (track != null) {
                    // Use API 23 WRITE_NON_BLOCKING so a stalled AudioTrack HAL never blocks
                    // SwitchableAudioRenderer's lifecycle lock or UI toggles.
                    track.write(audioData, 0, audioData.length, AudioTrack.WRITE_NON_BLOCKING);
                }
            }
        }
        else {
            LimeLog.info("Too much pending audio data: " + MoonBridge.getPendingAudioDuration() +" ms");
        }
    }

    @Override
    public void start() {
        int sessionId = -1;
        synchronized (trackLock) {
            if (track != null) {
                sessionId = track.getAudioSessionId();
            }
        }
        if (enableAudioFx && context != null && sessionId > 0) {
            Intent i = new Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION);
            i.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId);
            i.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.getPackageName());
            i.putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_GAME);
            context.sendBroadcast(i);
        }
    }

    @Override
    public void stop() {
        int sessionId = -1;
        synchronized (trackLock) {
            if (track != null) {
                sessionId = track.getAudioSessionId();
            }
        }
        if (enableAudioFx && context != null && sessionId > 0) {
            Intent i = new Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION);
            i.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId);
            i.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.getPackageName());
            context.sendBroadcast(i);
        }
    }

    @Override
    public void cleanup() {
        unregisterRouteMonitor();
        synchronized (trackLock) {
            if (track != null) {
                try {
                    track.pause();
                    track.flush();
                } catch (Exception ignored) {
                }
                track.release();
                track = null;
            }
        }
    }
}
