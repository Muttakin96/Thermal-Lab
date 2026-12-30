package com.revivelabs.volumebuttons;

import android.media.AudioManager;

public final class VolumePlusActivity extends VolumeActionActivity {
    @Override
    protected int getVolumeDirection() {
        return AudioManager.ADJUST_RAISE;
    }
}
