package com.limelight.binding.audio;

import android.content.Context;

import com.limelight.LimeLog;
import com.limelight.nvstream.av.audio.AudioRenderer;
import com.limelight.nvstream.jni.MoonBridge;

/**
 * AudioRenderer wrapper that supports zero-interruption live toggling of Client (this device)
 * audio playback mid-stream, even if the stream was originally launched with client audio off.
 */
public class SwitchableAudioRenderer implements AudioRenderer {
    private final Context context;
    private final boolean enableAudioFx;
    private final Object lifecycleLock = new Object();

    private volatile boolean clientAudioEnabled;
    private AndroidAudioRenderer delegate;
    private boolean setupDone = false;
    private boolean started = false;
    private boolean cleanedUp = false;

    private MoonBridge.AudioConfiguration savedAudioConfig;
    private int savedSampleRate;
    private int savedSamplesPerFrame;

    public SwitchableAudioRenderer(Context context, boolean enableAudioFx, boolean initialClientAudioEnabled) {
        this.context = context;
        this.enableAudioFx = enableAudioFx;
        this.clientAudioEnabled = initialClientAudioEnabled;
    }

    public boolean isClientAudioEnabled() {
        return clientAudioEnabled;
    }

    /**
     * Enables or disables local playback immediately without restarting the stream.
     */
    public void setClientAudioEnabled(boolean enabled) {
        this.clientAudioEnabled = enabled;
        synchronized (lifecycleLock) {
            if (!setupDone || cleanedUp) {
                return;
            }
            if (enabled) {
                if (delegate == null) {
                    AndroidAudioRenderer candidate = new AndroidAudioRenderer(context, enableAudioFx);
                    int err = candidate.setup(savedAudioConfig, savedSampleRate, savedSamplesPerFrame);
                    if (err == 0) {
                        if (started) {
                            candidate.start();
                        }
                        delegate = candidate;
                    } else {
                        LimeLog.warning("SwitchableAudioRenderer: failed to enable client audio (err=" + err + ")");
                    }
                }
            } else {
                if (delegate != null) {
                    try {
                        if (started) {
                            delegate.stop();
                        }
                        delegate.cleanup();
                    } catch (Throwable t) {
                        LimeLog.warning("SwitchableAudioRenderer: error releasing audio track: " + t.getMessage());
                    }
                    delegate = null;
                }
            }
        }
    }

    @Override
    public int setup(MoonBridge.AudioConfiguration audioConfiguration, int sampleRate, int samplesPerFrame) {
        synchronized (lifecycleLock) {
            this.savedAudioConfig = audioConfiguration;
            this.savedSampleRate = sampleRate;
            this.savedSamplesPerFrame = samplesPerFrame;
            this.setupDone = true;
            this.cleanedUp = false;

            if (clientAudioEnabled) {
                AndroidAudioRenderer candidate = new AndroidAudioRenderer(context, enableAudioFx);
                int err = candidate.setup(audioConfiguration, sampleRate, samplesPerFrame);
                if (err != 0) {
                    return err;
                }
                this.delegate = candidate;
            }
            return 0;
        }
    }

    @Override
    public void start() {
        synchronized (lifecycleLock) {
            this.started = true;
            if (delegate != null) {
                delegate.start();
            }
        }
    }

    @Override
    public void stop() {
        synchronized (lifecycleLock) {
            this.started = false;
            if (delegate != null) {
                delegate.stop();
            }
        }
    }

    @Override
    public void playDecodedAudio(short[] audioData) {
        if (!clientAudioEnabled) {
            return;
        }
        synchronized (lifecycleLock) {
            if (!clientAudioEnabled || cleanedUp || delegate == null) {
                return;
            }
            delegate.playDecodedAudio(audioData);
        }
    }

    @Override
    public void cleanup() {
        synchronized (lifecycleLock) {
            this.cleanedUp = true;
            this.started = false;
            if (delegate != null) {
                delegate.cleanup();
                delegate = null;
            }
        }
    }
}
