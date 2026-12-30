package com.revivelabs.volumebuttons;

import android.app.Activity;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.SystemClock;

public final class VolumeActionActivity extends Activity {
    private static final String PREFS_NAME = "volume_action";
    private static final String KEY_LAST_TAP = "last_tap_elapsed";
    private static final long PANEL_IDLE_TIMEOUT_MS = 2_000L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        AudioManager audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (audioManager != null && !audioManager.isVolumeFixed()) {
            long now = SystemClock.elapsedRealtime();
            SharedPreferences preferences =
                    getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            long lastTap = preferences.getLong(KEY_LAST_TAP, 0L);
            boolean showPanel = lastTap == 0L
                    || now < lastTap
                    || now - lastTap >= PANEL_IDLE_TIMEOUT_MS;

            preferences.edit().putLong(KEY_LAST_TAP, now).apply();

            if (showPanel) {
                audioManager.adjustStreamVolume(
                        getPanelStream(audioManager),
                        AudioManager.ADJUST_SAME,
                        AudioManager.FLAG_SHOW_UI
                );
            }

            // Keep stream selection inside AudioService, as with the hardware volume keys.
            // Do not request the panel here: FLAG_SHOW_UI can suppress rapid adjustments
            // while Android is bringing up its volume controller.
            audioManager.adjustSuggestedStreamVolume(
                    BuildConfig.VOLUME_DIRECTION,
                    AudioManager.USE_DEFAULT_STREAM_TYPE,
                    0
            );
        }

        finish();
    }

    private static int getPanelStream(AudioManager audioManager) {
        int mode = audioManager.getMode();

        if (mode == AudioManager.MODE_IN_CALL) {
            return AudioManager.STREAM_VOICE_CALL;
        }
        if (mode == AudioManager.MODE_IN_COMMUNICATION) {
            return audioManager.isBluetoothScoOn()
                    ? AudioManager.STREAM_BLUETOOTH_SCO
                    : AudioManager.STREAM_VOICE_CALL;
        }
        if (audioManager.isStreamActive(AudioManager.STREAM_RING, 5_000)) {
            return AudioManager.STREAM_RING;
        }
        if (audioManager.isStreamActive(AudioManager.STREAM_NOTIFICATION, 5_000)) {
            return AudioManager.STREAM_NOTIFICATION;
        }
        return AudioManager.STREAM_MUSIC;
    }
}
