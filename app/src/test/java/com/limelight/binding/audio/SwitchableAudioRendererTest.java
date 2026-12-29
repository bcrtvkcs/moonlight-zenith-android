package com.limelight.binding.audio;

import android.media.AudioDeviceInfo;

import com.limelight.nvstream.av.audio.AudioRenderer;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.PreferenceConfiguration;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SwitchableAudioRendererTest {

    private static final MoonBridge.AudioConfiguration STEREO =
            new MoonBridge.AudioConfiguration(2, 0x3);

    private static final class FakeRenderer implements AudioRenderer {
        final int setupResult;
        int setupCalls;
        int startCalls;
        int stopCalls;
        int playCalls;
        int cleanupCalls;

        FakeRenderer(int setupResult) {
            this.setupResult = setupResult;
        }

        @Override
        public int setup(MoonBridge.AudioConfiguration audioConfiguration, int sampleRate, int samplesPerFrame) {
            setupCalls++;
            return setupResult;
        }

        @Override
        public void start() {
            startCalls++;
        }

        @Override
        public void stop() {
            stopCalls++;
        }

        @Override
        public void playDecodedAudio(short[] audioData) {
            playCalls++;
        }

        @Override
        public void cleanup() {
            cleanupCalls++;
        }
    }

    @Test
    public void testBackendSelectorMatrix() {
        assertEquals(AudioBackendSelector.Backend.OBOE,
                AudioBackendSelector.selectPreferredBackend(PreferenceConfiguration.AUDIO_BACKEND_AUTO, false, true));
        assertEquals(AudioBackendSelector.Backend.AUDIOTRACK,
                AudioBackendSelector.selectPreferredBackend(PreferenceConfiguration.AUDIO_BACKEND_AUTO, true, true));
        assertEquals(AudioBackendSelector.Backend.AUDIOTRACK,
                AudioBackendSelector.selectPreferredBackend(PreferenceConfiguration.AUDIO_BACKEND_AUTO, false, false));
        assertEquals(AudioBackendSelector.Backend.OBOE,
                AudioBackendSelector.selectPreferredBackend(PreferenceConfiguration.AUDIO_BACKEND_OBOE, true, true));
        assertEquals(AudioBackendSelector.Backend.AUDIOTRACK,
                AudioBackendSelector.selectPreferredBackend(PreferenceConfiguration.AUDIO_BACKEND_OBOE, false, false));
        assertEquals(AudioBackendSelector.Backend.AUDIOTRACK,
                AudioBackendSelector.selectPreferredBackend(PreferenceConfiguration.AUDIO_BACKEND_AUDIOTRACK, false, true));
    }

    @Test
    public void testAutoModeUsesOboeWhenAvailable() {
        FakeRenderer oboe = new FakeRenderer(0);
        FakeRenderer track = new FakeRenderer(0);
        SwitchableAudioRenderer renderer = new SwitchableAudioRenderer(
                false, true, PreferenceConfiguration.AUDIO_BACKEND_AUTO,
                new SwitchableAudioRenderer.BackendFactory() {
                    @Override public boolean isOboeAvailable() { return true; }
                    @Override public AudioRenderer createOboeRenderer() { return oboe; }
                    @Override public AudioRenderer createAudioTrackRenderer() { return track; }
                });

        assertEquals(0, renderer.setup(STEREO, 48000, 240));
        assertEquals(AudioBackendSelector.Backend.OBOE, renderer.getActiveBackend());
        renderer.start();
        renderer.playDecodedAudio(new short[480]);
        renderer.stop();
        renderer.cleanup();

        assertEquals(1, oboe.setupCalls);
        assertEquals(1, oboe.startCalls);
        assertEquals(1, oboe.playCalls);
        assertEquals(1, oboe.stopCalls);
        assertEquals(1, oboe.cleanupCalls);
        assertEquals(0, track.setupCalls);
    }

    @Test
    public void testOboeFailureAutomaticallyFallsBackToAudioTrack() {
        FakeRenderer failingOboe = new FakeRenderer(-2);
        FakeRenderer track = new FakeRenderer(0);
        SwitchableAudioRenderer renderer = new SwitchableAudioRenderer(
                false, true, PreferenceConfiguration.AUDIO_BACKEND_AUTO,
                new SwitchableAudioRenderer.BackendFactory() {
                    @Override public boolean isOboeAvailable() { return true; }
                    @Override public AudioRenderer createOboeRenderer() { return failingOboe; }
                    @Override public AudioRenderer createAudioTrackRenderer() { return track; }
                });

        assertEquals(0, renderer.setup(STEREO, 48000, 240));
        assertEquals(AudioBackendSelector.Backend.AUDIOTRACK, renderer.getActiveBackend());
        renderer.start();
        renderer.playDecodedAudio(new short[480]);
        renderer.stop();
        renderer.cleanup();

        assertEquals(1, failingOboe.setupCalls);
        assertEquals(1, failingOboe.cleanupCalls);
        assertEquals(1, track.setupCalls);
        assertEquals(1, track.startCalls);
        assertEquals(1, track.playCalls);
        assertEquals(1, track.stopCalls);
        assertEquals(1, track.cleanupCalls);
    }

    @Test
    public void testMidStreamClientAudioToggleRecreatesOboeCleanly() {
        final FakeRenderer[] created = new FakeRenderer[2];
        final int[] idx = new int[]{0};
        SwitchableAudioRenderer renderer = new SwitchableAudioRenderer(
                false, false, PreferenceConfiguration.AUDIO_BACKEND_AUTO,
                new SwitchableAudioRenderer.BackendFactory() {
                    @Override public boolean isOboeAvailable() { return true; }
                    @Override public AudioRenderer createOboeRenderer() {
                        FakeRenderer r = new FakeRenderer(0);
                        created[idx[0]++] = r;
                        return r;
                    }
                    @Override public AudioRenderer createAudioTrackRenderer() {
                        return new FakeRenderer(0);
                    }
                });

        // Stream starts muted on client
        assertEquals(0, renderer.setup(STEREO, 48000, 240));
        renderer.start();
        assertNull(renderer.getActiveBackend());
        renderer.playDecodedAudio(new short[480]);
        assertEquals(0, idx[0]);

        // Enable client audio mid-stream
        renderer.setClientAudioEnabled(true);
        assertEquals(AudioBackendSelector.Backend.OBOE, renderer.getActiveBackend());
        assertEquals(1, created[0].setupCalls);
        assertEquals(1, created[0].startCalls);
        renderer.playDecodedAudio(new short[480]);
        assertEquals(1, created[0].playCalls);

        // Disable client audio mid-stream
        renderer.setClientAudioEnabled(false);
        assertNull(renderer.getActiveBackend());
        assertEquals(1, created[0].stopCalls);
        assertEquals(1, created[0].cleanupCalls);

        // Re-enable client audio mid-stream
        renderer.setClientAudioEnabled(true);
        assertEquals(AudioBackendSelector.Backend.OBOE, renderer.getActiveBackend());
        assertEquals(1, created[1].setupCalls);
        assertEquals(1, created[1].startCalls);

        renderer.stop();
        renderer.cleanup();
        assertEquals(1, created[1].stopCalls);
        assertEquals(1, created[1].cleanupCalls);
    }

    @Test
    public void testBluetoothDeviceTypeClassification() {
        assertTrue(AudioRouteHelper.isBluetoothDeviceType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP));
        assertTrue(AudioRouteHelper.isBluetoothDeviceType(AudioDeviceInfo.TYPE_BLUETOOTH_SCO));
        assertTrue(AudioRouteHelper.isBluetoothDeviceType(AudioDeviceInfo.TYPE_BLE_HEADSET));
        assertTrue(AudioRouteHelper.isBluetoothDeviceType(AudioDeviceInfo.TYPE_BLE_SPEAKER));
        assertTrue(AudioRouteHelper.isBluetoothDeviceType(AudioDeviceInfo.TYPE_HEARING_AID));
        assertFalse(AudioRouteHelper.isBluetoothDeviceType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER));
        assertFalse(AudioRouteHelper.isBluetoothDeviceType(AudioDeviceInfo.TYPE_WIRED_HEADPHONES));
        assertFalse(AudioRouteHelper.isBluetoothDeviceType(AudioDeviceInfo.TYPE_USB_HEADSET));
    }
}
