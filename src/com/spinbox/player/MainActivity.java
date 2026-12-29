package com.spinbox.player;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;

import com.spinbox.player.ui.Controller;
import com.spinbox.player.ui.DeviceView;

public final class MainActivity extends Activity {
    private DeviceView view;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        view = new DeviceView(this);
        setContentView(view);
        view.requestFocus();
        hideBars();
        if (state == null) voice(getIntent());
    }

    @Override
    protected void onNewIntent(android.content.Intent i) {
        super.onNewIntent(i);
        voice(i);
    }

    /** "Play ... on Spinbox" from the Assistant. */
    private void voice(android.content.Intent i) {
        if (i != null && "android.media.action.MEDIA_PLAY_FROM_SEARCH".equals(i.getAction()))
            view.ctl.player.car.search(i.getStringExtra(android.app.SearchManager.QUERY), i.getExtras());
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideBars();
    }

    @SuppressWarnings("deprecation")
    private void hideBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        view.resume();
    }

    @Override
    protected void onPause() {
        view.pause();
        view.ctl.player.save();
        super.onPause();
    }

    /** Charger on/off: Awake on Charger keeps the screen on while charging (wireless by default). */
    private final android.content.BroadcastReceiver battery = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context c, android.content.Intent i) {
            view.ctl.updateAwake(i.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0));
        }
    };

    @Override
    protected void onStart() {
        super.onStart();
        android.content.IntentFilter f = new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(battery, f, android.content.Context.RECEIVER_EXPORTED);
        else registerReceiver(battery, f);
    }

    @Override
    protected void onStop() {
        try { unregisterReceiver(battery); } catch (Exception ignored) {}
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        view.ctl.sound.release();
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (!view.ctl.back()) super.onBackPressed();
        view.invalidate();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        Controller c = view.ctl;
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                view.keyTick(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_LEFT:
                view.keyTick(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                c.press(Controller.Btn.SELECT);
                return true;
            case KeyEvent.KEYCODE_SPACE:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                c.press(Controller.Btn.PLAY);
                return true;
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                c.press(Controller.Btn.NEXT);
                return true;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                c.press(Controller.Btn.PREV);
                return true;
            case KeyEvent.KEYCODE_M:
            case KeyEvent.KEYCODE_MENU:
                c.press(Controller.Btn.MENU);
                return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
