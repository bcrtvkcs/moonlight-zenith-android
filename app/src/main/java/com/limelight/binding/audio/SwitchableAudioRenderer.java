package com.limelight.binding.audio;

import android.content.Context;

import com.limelight.LimeLog;
import com.limelight.nvstream.av.audio.AudioRenderer;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.PreferenceConfiguration;

/**
 * AudioRenderer wrapper that supports zero-interruption live toggling of Client (this device)
 * audio playback mid-stream, as well as seamless selection and automatic fallback between
 * Google Oboe (AAudio low-latency) and Android AudioTrack.
 */
public class SwitchableAudioRenderer implements AudioRenderer {

    interface BackendFactory {
        boolean isOboeAvailable();
        AudioRenderer createOboeRenderer();
        AudioRenderer createAudioTrackRenderer();
    }

    private final boolean enableAudioFx;
    private final String audioBackendPreference;
    private final BackendFactory backendFactory;
    private final Object lifecycleLock = new Object();

    private volatile boolean clientAudioEnabled;
    private AudioRenderer delegate;
    private AudioBackendSelector.Backend activeBackend;
    private boolean setupDone = false;
    private boolean started = false;
    private boolean cleanedUp = false;

    private MoonBridge.AudioConfiguration savedAudioConfig;
    private int savedSampleRate;
    private int savedSamplesPerFrame;

    public SwitchableAudioRenderer(Context context, boolean enableAudioFx, boolean initialClientAudioEnabled) {
        this(context, enableAudioFx, initialClientAudioEnabled, PreferenceConfiguration.DEFAULT_AUDIO_BACKEND);
    }

    public SwitchableAudioRenderer(final Context context,
                                   final boolean enableAudioFx,
                                   boolean initialClientAudioEnabled,
                                   String audioBackendPreference) {
        this(enableAudioFx, initialClientAudioEnabled, audioBackendPreference, new BackendFactory() {
            @Override
            public boolean isOboeAvailable() {
                return OboeAudioRenderer.isNativeAvailable();
            }

            @Override
            public AudioRenderer createOboeRenderer() {
                return new OboeAudioRenderer(context, enableAudioFx);
            }

            @Override
            public AudioRenderer createAudioTrackRenderer() {
                return new AndroidAudioRenderer(context, enableAudioFx);
            }
        });
    }

    SwitchableAudioRenderer(boolean enableAudioFx,
                            boolean initialClientAudioEnabled,
                            String audioBackendPreference,
                            BackendFactory backendFactory) {
        this.enableAudioFx = enableAudioFx;
        this.clientAudioEnabled = initialClientAudioEnabled;
        this.audioBackendPreference = audioBackendPreference != null
                ? audioBackendPreference
                : PreferenceConfiguration.DEFAULT_AUDIO_BACKEND;
        this.backendFactory = backendFactory;
    }

    public boolean isClientAudioEnabled() {
        return clientAudioEnabled;
    }

    public AudioBackendSelector.Backend getActiveBackend() {
        synchronized (lifecycleLock) {
            return activeBackend;
        }
    }

    private int createAndSetupDelegateLocked(MoonBridge.AudioConfiguration audioConfiguration,
                                             int sampleRate,
                                             int samplesPerFrame) {
        AudioBackendSelector.Backend preferred = AudioBackendSelector.selectPreferredBackend(
                audioBackendPreference, enableAudioFx, backendFactory.isOboeAvailable());

        if (preferred == AudioBackendSelector.Backend.OBOE) {
            AudioRenderer oboeCandidate = backendFactory.createOboeRenderer();
            int oboeErr = oboeCandidate.setup(audioConfiguration, sampleRate, samplesPerFrame);
            if (oboeErr == 0) {
                this.delegate = oboeCandidate;
                this.activeBackend = AudioBackendSelector.Backend.OBOE;
                return 0;
            }
            LimeLog.warning("SwitchableAudioRenderer: Oboe setup failed (err=" + oboeErr +
                    "), falling back to Android AudioTrack");
            try {
                oboeCandidate.cleanup();
            } catch (Throwable ignored) {
            }
        }

        AudioRenderer trackCandidate = backendFactory.createAudioTrackRenderer();
        int trackErr = trackCandidate.setup(audioConfiguration, sampleRate, samplesPerFrame);
        if (trackErr == 0) {
            this.delegate = trackCandidate;
            this.activeBackend = AudioBackendSelector.Backend.AUDIOTRACK;
            return 0;
        }

        this.delegate = null;
        this.activeBackend = null;
        return trackErr;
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
                    int err = createAndSetupDelegateLocked(savedAudioConfig, savedSampleRate, savedSamplesPerFrame);
                    if (err == 0) {
                        if (started && delegate != null) {
                            delegate.start();
                        }
                    } else {
                        this.clientAudioEnabled = false;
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
                        LimeLog.warning("SwitchableAudioRenderer: error releasing audio backend: " + t.getMessage());
                    }
                    delegate = null;
                    activeBackend = null;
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
                return createAndSetupDelegateLocked(audioConfiguration, sampleRate, samplesPerFrame);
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
                activeBackend = null;
            }
        }
    }
}
