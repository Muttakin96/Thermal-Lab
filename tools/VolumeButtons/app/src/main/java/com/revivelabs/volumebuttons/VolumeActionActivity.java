package com.revivelabs.volumebuttons;

import android.app.Activity;
import android.media.AudioManager;
import android.os.Bundle;

public final class VolumeActionActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        AudioManager audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (audioManager != null && !audioManager.isVolumeFixed()) {
            audioManager.adjustSuggestedStreamVolume(
                    BuildConfig.VOLUME_DIRECTION,
                    AudioManager.USE_DEFAULT_STREAM_TYPE,
                    0
            );
        }

        finish();
    }
}
