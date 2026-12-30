package com.revivelabs.volumebuttons;

import android.app.Activity;
import android.media.AudioManager;
import android.os.Bundle;

public abstract class VolumeActionActivity extends Activity {
    protected abstract int getVolumeDirection();

    @Override
    protected final void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        AudioManager audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (audioManager != null && !audioManager.isVolumeFixed()) {
            audioManager.adjustSuggestedStreamVolume(
                    getVolumeDirection(),
                    AudioManager.USE_DEFAULT_STREAM_TYPE,
                    0
            );
        }

        finish();
    }
}
