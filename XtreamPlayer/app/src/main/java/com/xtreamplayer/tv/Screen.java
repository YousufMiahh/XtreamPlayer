package com.xtreamplayer.tv;

import android.app.Activity;
import android.view.KeyEvent;

/** A screen you move around: background work gives way while you do (see Async.busy). */
abstract class Screen extends Activity {
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        Async.keyPressed();
        return super.dispatchKeyEvent(e);
    }
}
