package com.karlp1724.taglens;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.startapp.sdk.adsbase.Ad;
import com.startapp.sdk.adsbase.StartAppAd;
import com.startapp.sdk.adsbase.adlisteners.AdDisplayListener;
import com.startapp.sdk.adsbase.adlisteners.AdEventListener;
import com.startapp.sdk.adsbase.adlisteners.VideoListener;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Free first analysis each day; after that, a short rewarded video ad unlocks each new video.
 * Re-opening a video already analyzed today is free. If no ad is available, the analysis goes ahead for free.
 */
final class Gate {
    private Gate() { }

    static final int FREE_PER_DAY = 1;
    private static final long LOAD_TIMEOUT_MS = 12000;

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("gate", Context.MODE_PRIVATE); }

    private static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()); }

    private static void rollDay(Context c) {
        SharedPreferences p = prefs(c);
        if (!today().equals(p.getString("day", ""))) {
            p.edit().putString("day", today()).putInt("used", 0).putStringSet("ids", new HashSet<String>()).apply();
        }
    }

    static int freeLeft(Context c) {
        rollDay(c);
        return Math.max(0, FREE_PER_DAY - prefs(c).getInt("used", 0));
    }

    private static boolean seenToday(Context c, String id) {
        rollDay(c);
        return prefs(c).getStringSet("ids", new HashSet<String>()).contains(id);
    }

    /** Records an analysis that has been allowed (free or unlocked). */
    private static void record(Context c, String id, boolean free) {
        rollDay(c);
        SharedPreferences p = prefs(c);
        Set<String> ids = new HashSet<String>(p.getStringSet("ids", new HashSet<String>()));
        ids.add(id);
        SharedPreferences.Editor e = p.edit().putStringSet("ids", ids);
        if (free) e.putInt("used", p.getInt("used", 0) + 1);
        e.apply();
    }

    /** Runs {@code go} straight away if this analysis is free; otherwise asks the user to watch an ad first. */
    static void request(final Activity a, final String videoKey, final Runnable go) {
        if (videoKey.length() > 0 && seenToday(a, videoKey)) { go.run(); return; }
        if (freeLeft(a) > 0) { record(a, videoKey, true); go.run(); return; }
        new AlertDialog.Builder(a, Pal.dialog())
                .setTitle("Watch a short ad to analyze")
                .setMessage("Your free analysis for today is used. Watch one short video ad to analyze this video.\n\n"
                        + "Ads keep TagLens free. Videos you've already analyzed today open without an ad, and you get a new free analysis tomorrow.")
                .setPositiveButton("Watch ad", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { showAd(a, videoKey, go); }
                })
                .setNegativeButton("Not now", null)
                .show();
    }

    private static void showAd(final Activity a, final String videoKey, final Runnable go) {
        final ProgressDialog wait = new ProgressDialog(a, Pal.dialog());
        wait.setMessage("Loading ad…");
        wait.setCancelable(false);
        wait.show();
        final Handler h = new Handler(Looper.getMainLooper());
        final boolean[] done = {false};
        final boolean[] rewarded = {false};

        // No ad within the time limit: let the user through rather than blocking them.
        final Runnable fallback = new Runnable() {
            @Override public void run() {
                if (done[0]) return;
                done[0] = true;
                dismiss(wait);
                if (a.isFinishing()) return;
                Toast.makeText(a, "No ad available right now. This one's free!", Toast.LENGTH_SHORT).show();
                record(a, videoKey, false);
                go.run();
            }
        };
        h.postDelayed(fallback, LOAD_TIMEOUT_MS);

        try {
            final StartAppAd ad = new StartAppAd(a);
            ad.setVideoListener(new VideoListener() {
                @Override public void onVideoCompleted() { rewarded[0] = true; }
            });
            ad.loadAd(StartAppAd.AdMode.REWARDED_VIDEO, new AdEventListener() {
                @Override public void onReceiveAd(Ad x) {
                    if (done[0]) return;
                    done[0] = true;
                    h.removeCallbacks(fallback);
                    dismiss(wait);
                    if (a.isFinishing()) return;
                    boolean shown = ad.showAd(new AdDisplayListener() {
                        @Override public void adHidden(Ad y) {
                            if (a.isFinishing()) return;
                            if (rewarded[0]) {
                                record(a, videoKey, false);
                                go.run();
                            } else {
                                Toast.makeText(a, "Watch the whole ad to unlock this analysis.", Toast.LENGTH_LONG).show();
                            }
                        }
                        @Override public void adDisplayed(Ad y) { }
                        @Override public void adClicked(Ad y) { }
                        @Override public void adNotDisplayed(Ad y) { freeInstead(a, videoKey, go); }
                    });
                    if (!shown) freeInstead(a, videoKey, go);
                }
                @Override public void onFailedToReceiveAd(Ad x) {
                    h.removeCallbacks(fallback);
                    fallback.run();
                }
            });
        } catch (Throwable t) {
            h.removeCallbacks(fallback);
            fallback.run();
        }
    }

    private static void freeInstead(Activity a, String videoKey, Runnable go) {
        if (a.isFinishing()) return;
        Toast.makeText(a, "No ad available right now. This one's free!", Toast.LENGTH_SHORT).show();
        record(a, videoKey, false);
        go.run();
    }

    private static void dismiss(ProgressDialog d) {
        try { if (d.isShowing()) d.dismiss(); } catch (Exception ignored) { }
    }
}
