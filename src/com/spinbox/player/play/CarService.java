package com.spinbox.player.play;

import android.media.browse.MediaBrowser;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.media.MediaBrowserService;

import java.util.Arrays;
import java.util.List;

/** Android Auto's way in: hands over the menus (CarMenu) and the player's media session. */
public final class CarService extends MediaBrowserService {
    /** Who may browse the library: Android Auto, its test tools, Google Assistant, and Spinbox itself. */
    private static final List<String> ALLOWED = Arrays.asList(
            "com.google.android.projection.gearhead", "com.google.android.autosimulator",
            "com.google.android.googlequicksearchbox", "com.google.android.carassistant", "com.spinbox.player");

    private Player p;

    @Override
    public void onCreate() {
        super.onCreate();
        p = Player.get(this);
        setSessionToken(p.sessionToken());
        p.publish();
        p.car.warm();
    }

    @Override
    public BrowserRoot onGetRoot(String pkg, int uid, Bundle hints) {
        if (!ALLOWED.contains(pkg)) return null;
        ArtProvider.allow(this, pkg);
        Bundle x = new Bundle();
        x.putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true);
        x.putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", CarMenu.STYLE_LIST);
        x.putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", CarMenu.STYLE_LIST);
        return new BrowserRoot(CarMenu.ROOT, x);
    }

    @Override
    public void onLoadChildren(String id, Result<List<MediaBrowser.MediaItem>> result) {
        result.detach();
        Handler main = new Handler(Looper.getMainLooper());
        p.car.children(id, list -> main.post(() -> result.sendResult(list)));
    }
}
