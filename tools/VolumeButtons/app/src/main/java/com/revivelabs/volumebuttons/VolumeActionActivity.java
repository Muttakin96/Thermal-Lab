package com.revivelabs.volumebuttons;

import android.app.Activity;
import android.media.AudioManager;
import android.os.Bundle;

public final class VolumeActionActivity extends Activity {
    private static final String PREFS_NAME = "volume_action_state";
    private static final String LAST_TAP_KEY = "last_tap_time";
    private static final long PANEL_REOPEN_DELAY_MS = 2_000L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        AudioManager audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (audioManager != null) {
            long now = System.currentTimeMillis();
            android.content.SharedPreferences preferences =
                    getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            long lastTap = preferences.getLong(LAST_TAP_KEY, 0L);

            int flags = now - lastTap >= PANEL_REOPEN_DELAY_MS
                    ? AudioManager.FLAG_SHOW_UI
                    : 0;

            audioManager.adjustSuggestedStreamVolume(
                    BuildConfig.VOLUME_DIRECTION,
                    AudioManager.USE_DEFAULT_STREAM_TYPE,
                    flags
            );

            preferences.edit().putLong(LAST_TAP_KEY, now).apply();
        }

        finish();
    }
}
