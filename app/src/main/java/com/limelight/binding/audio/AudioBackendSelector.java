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
        if (PreferenceConfiguration.AUDIO_BACKEND_OBOE.equals(configuredBackend)) {
            return Backend.OBOE;
        }
        // In AUTO mode, route AudioFX equalizer sessions through AudioTrack (which already disables
        // low-latency mode for effect compatibility) and use Oboe for all low-latency streams.
        return enableAudioFx ? Backend.AUDIOTRACK : Backend.OBOE;
    }
}
