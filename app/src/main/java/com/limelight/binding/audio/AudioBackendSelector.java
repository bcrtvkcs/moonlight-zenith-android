package com.limelight.binding.audio;

import com.limelight.preferences.PreferenceConfiguration;

/**
 * Pure audio backend selection helper determining whether Google Oboe should be attempted
 * before falling back to Android AudioTrack.
 */
public final class AudioBackendSelector {

    public enum Backend {
        OBOE,
        AUDIOTRACK
    }

    private AudioBackendSelector() {
    }

    public static Backend selectPreferredBackend(String configuredBackend,
                                                 boolean enableAudioFx,
                                                 boolean oboeNativeAvailable) {
        if (!oboeNativeAvailable) {
            return Backend.AUDIOTRACK;
        }
        if (PreferenceConfiguration.AUDIO_BACKEND_AUDIOTRACK.equals(configuredBackend)) {
            return Backend.AUDIOTRACK;
        }
        // Default and explicit Oboe (including migrated legacy "auto") both prefer Oboe;
        // SwitchableAudioRenderer falls back to AudioTrack automatically if Oboe setup fails.
        return Backend.OBOE;
    }
}
