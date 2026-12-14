package com.karlp1724.taglens;

import android.app.Activity;
import android.view.Gravity;
import android.widget.FrameLayout;

import com.startapp.sdk.ads.banner.Banner;
import com.startapp.sdk.adsbase.StartAppSDK;

/** Start.io banner at the bottom of the screen. Disabled while APP_ID is empty. */
final class Ads {
    private Ads() { }
    static final String APP_ID = "";
    private static boolean started;

    static boolean enabled() { return APP_ID.length() > 0; }

    static void init(Activity a) {
        if (started || !enabled()) return;
        started = true;
        try { StartAppSDK.init(a, APP_ID); } catch (Throwable ignored) { }
    }

    static void addBanner(Activity a, FrameLayout container) {
        if (!enabled()) { container.setVisibility(android.view.View.GONE); return; }
        try {
            container.addView(new Banner(a), new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        } catch (Throwable t) {
            container.setVisibility(android.view.View.GONE);
        }
    }
}
