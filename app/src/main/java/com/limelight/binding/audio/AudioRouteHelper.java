package com.limelight.binding.audio;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;

import com.limelight.LimeLog;

import java.util.List;

/**
 * Shared audio output routing helper used by both OboeAudioRenderer and AndroidAudioRenderer
 * to detect active Bluetooth A2DP / BLE Audio routes and apply jitter-tolerant buffering.
 */
final class AudioRouteHelper {

    private AudioRouteHelper() {
    }

    static boolean isBluetoothDeviceType(int deviceType) {
        return deviceType == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                deviceType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                deviceType == AudioDeviceInfo.TYPE_HEARING_AID ||
                deviceType == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                deviceType == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                deviceType == AudioDeviceInfo.TYPE_BLE_BROADCAST;
    }

    private static boolean isWiredOrExternalNonBluetoothType(int deviceType) {
        return deviceType == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                deviceType == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                deviceType == AudioDeviceInfo.TYPE_USB_DEVICE ||
                deviceType == AudioDeviceInfo.TYPE_USB_HEADSET ||
                deviceType == AudioDeviceInfo.TYPE_HDMI ||
                deviceType == AudioDeviceInfo.TYPE_LINE_ANALOG ||
                deviceType == AudioDeviceInfo.TYPE_LINE_DIGITAL;
    }

    @SuppressWarnings("deprecation")
    static boolean isBluetoothOutputActive(Context context) {
        if (context == null) {
            return false;
        }
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) {
            return false;
        }

        // On Android 13+ (API 33+), query the exact active output devices for USAGE_GAME
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build();
                List<AudioDeviceInfo> routed = am.getAudioDevicesForAttributes(attrs);
                if (routed != null && !routed.isEmpty()) {
                    for (AudioDeviceInfo dev : routed) {
                        if (isBluetoothDeviceType(dev.getType())) {
                            return true;
                        }
                    }
                    return false;
                }
            } catch (Throwable t) {
                LimeLog.warning("AudioRouteHelper: getAudioDevicesForAttributes failed: " + t.getMessage());
            }
        }

        if (am.isBluetoothA2dpOn() || am.isBluetoothScoOn()) {
            return true;
        }

        boolean hasBluetooth = false;
        boolean hasWired = false;
        AudioDeviceInfo[] outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
        if (outputs != null) {
            for (AudioDeviceInfo dev : outputs) {
                int type = dev.getType();
                if (isBluetoothDeviceType(type)) {
                    hasBluetooth = true;
                } else if (isWiredOrExternalNonBluetoothType(type)) {
                    hasWired = true;
                }
            }
        }
        return hasBluetooth && !hasWired;
    }
}
