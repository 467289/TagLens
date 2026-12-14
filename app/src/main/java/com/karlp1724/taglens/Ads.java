package com.karlp1724.taglens;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.telephony.TelephonyManager;
import android.view.Gravity;
import android.widget.FrameLayout;

import com.startapp.sdk.ads.banner.Banner;
import com.startapp.sdk.adsbase.StartAppSDK;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Start.io banner at the bottom of the screen, plus the personalised-ads consent for EEA/UK users. */
final class Ads {
    private Ads() { }

    static final String APP_ID = "211655593";

    private static final Set<String> CONSENT_REGION = new HashSet<String>(Arrays.asList(
            "AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR", "DE", "GR", "HU", "IE", "IT", "LV", "LT",
            "LU", "MT", "NL", "PL", "PT", "RO", "SK", "SI", "ES", "SE", "IS", "LI", "NO", "GB", "CH"));

    private static boolean started;

    static void init(Activity a) {
        if (started) return;
        started = true;
        try {
            StartAppSDK.init(a, APP_ID);
            SharedPreferences p = prefs(a);
            if (p.contains("adConsent")) {
                StartAppSDK.setUserConsent(a, "pas", p.getLong("adConsentTime", System.currentTimeMillis()), p.getBoolean("adConsent", false));
            }
        } catch (Throwable ignored) { }
    }

    static void askConsentIfNeeded(Activity a) {
        if (!needsConsent(a) || prefs(a).contains("adConsent")) return;
        showConsentDialog(a);
    }

    static boolean needsConsent(Context c) { return CONSENT_REGION.contains(country(c)); }

    static void showConsentDialog(final Activity a) {
        new AlertDialog.Builder(a, Pal.dialog())
                .setTitle("Ads in TagLens")
                .setMessage("TagLens is free and shows a small ad at the bottom of the screen. Ads are provided by Start.io.\n\n"
                        + "May Start.io use your device's advertising ID and general location to show ads that match your interests? "
                        + "If you choose \"No\", you'll still see ads, but they won't be personalised.\n\n"
                        + "You can change this any time from the ? button.")
                .setCancelable(false)
                .setPositiveButton("Yes, personalise", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { setConsent(a, true); }
                })
                .setNegativeButton("No", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { setConsent(a, false); }
                })
                .show();
    }

    static void setConsent(Context c, boolean granted) {
        long now = System.currentTimeMillis();
        prefs(c).edit().putBoolean("adConsent", granted).putLong("adConsentTime", now).apply();
        try { StartAppSDK.setUserConsent(c, "pas", now, granted); } catch (Throwable ignored) { }
    }

    static void addBanner(Activity a, FrameLayout container) {
        try {
            container.addView(new Banner(a), new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        } catch (Throwable t) {
            container.setVisibility(android.view.View.GONE);
        }
    }

    private static String country(Context c) {
        try {
            TelephonyManager tm = (TelephonyManager) c.getSystemService(Context.TELEPHONY_SERVICE);
            if (tm != null) {
                String s = tm.getSimCountryIso();
                if (s != null && s.length() == 2) return s.toUpperCase(Locale.US);
                s = tm.getNetworkCountryIso();
                if (s != null && s.length() == 2) return s.toUpperCase(Locale.US);
            }
        } catch (Throwable ignored) { }
        return Locale.getDefault().getCountry().toUpperCase(Locale.US);
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("settings", Context.MODE_PRIVATE); }
}
