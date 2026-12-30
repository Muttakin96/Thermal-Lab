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
                // Let AudioService select the same stream as the hardware volume keys.
                audioManager.adjustSuggestedStreamVolume(
                        AudioManager.ADJUST_SAME,
                        AudioManager.USE_DEFAULT_STREAM_TYPE,
                        AudioManager.FLAG_SHOW_UI
                );
            }

            // Apply every tap without repeatedly reopening or dismissing the panel.
            audioManager.adjustSuggestedStreamVolume(
                    BuildConfig.VOLUME_DIRECTION,
                    AudioManager.USE_DEFAULT_STREAM_TYPE,
                    0
            );
        }

        finish();
    }
}
