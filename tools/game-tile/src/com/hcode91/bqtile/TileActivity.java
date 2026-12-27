package com.hcode91.bqtile;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Toast;

/** Asks Backlog Quest to start this tile's game, then closes. */
public final class TileActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            Bundle meta = getPackageManager()
                .getActivityInfo(getComponentName(), PackageManager.GET_META_DATA).metaData;
            startActivity(new Intent(Intent.ACTION_VIEW)
                .setClassName("com.backlogquest.app", "com.backlogquest.app.MainActivity")
                .putExtra("play_game", String.valueOf(meta.get("game")))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            Toast.makeText(getApplicationContext(), "Install Backlog Quest to start this game", Toast.LENGTH_LONG).show();
        }
        finish();
    }
}
