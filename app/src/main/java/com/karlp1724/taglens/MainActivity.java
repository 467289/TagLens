package com.karlp1724.taglens;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/** TagLens: analyse a public video link, or write titles/descriptions/tags for your own video. */
public class MainActivity extends Activity {

    static final String PRIVACY_URL = "https://467289.github.io/taglens-privacy.html";

    /** YouTube Data API key (Android-restricted). It is not in the source code: the release build
     *  carries it in assets/yt_key.txt. Missing = basic YouTube info only. */
    private static String ytKey;
    static synchronized String ytKey(Context c) {
        if (ytKey == null) {
            ytKey = "";
            try {
                java.io.InputStream in = c.getAssets().open("yt_key.txt");
                byte[] buf = new byte[256]; int n = in.read(buf); in.close();
                if (n > 0) ytKey = new String(buf, 0, n, "UTF-8").trim();
            } catch (Exception ignored) { }
        }
        return ytKey;
    }

    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private TextView tabAnalyze, tabMine;
    private LinearLayout analyzePanel, minePanel, results;
    private EditText linkField, manualField, topicField, aboutField;
    private LinearLayout manualBox, recentBox;
    private TextView manualHint;
    private ProgressBar progress;
    private ScrollView scroll;
    private int targetPlatform = TextKit.YOUTUBE;
    private LinearLayout analyzeTargets, mineTargets;
    private Fetcher.VideoInfo lastInfo;
    private int similarToken;
    private TextView freeNote;

    @Override
    protected void onCreate(Bundle b) {
        Pal.load(this);
        setTheme(Pal.theme());
        super.onCreate(b);
        prefs = getSharedPreferences("taglens", MODE_PRIVATE);
        Ads.init(this);
        buildUi();
        Ads.askConsentIfNeeded(this);
        handleShare(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        handleShare(i);
    }

    /** Links shared from the YouTube / TikTok / Facebook apps open straight into Analyze. */
    private void handleShare(Intent i) {
        if (i == null || !Intent.ACTION_SEND.equals(i.getAction())) return;
        String text = i.getStringExtra(Intent.EXTRA_TEXT);
        String url = Fetcher.findUrl(text);
        if (url.length() == 0) return;
        selectTab(true);
        linkField.setText(url);
        analyze();
    }

    // ================================================================== layout

    private int dp(float v) { return Ui.dp(this, v); }

    private void buildUi() {
        getWindow().setStatusBarColor(Pal.header1());
        getWindow().setNavigationBarColor(Pal.bg());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Pal.bg());

        // header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(20), dp(18), dp(20), dp(18));
        header.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{Pal.header1(), Pal.header2()}));
        LinearLayout hrow = new LinearLayout(this);
        hrow.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = Ui.text(this, "TagLens", 26, Color.WHITE, true);
        hrow.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView help = Ui.text(this, "?", 20, Color.WHITE, true);
        help.setGravity(Gravity.CENTER);
        help.setBackground(Ui.ripple(0x33FFFFFF, dp(20)));
        help.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showHelp(); } });
        hrow.addView(help, new LinearLayout.LayoutParams(dp(40), dp(40)));
        header.addView(hrow);
        header.addView(Ui.text(this, "Titles, tags & summaries for videos", 14, 0xE6FFFFFF, false));
        root.addView(header);

        // tabs
        LinearLayout tabs = new LinearLayout(this);
        tabs.setPadding(dp(16), dp(12), dp(16), dp(4));
        LinearLayout seg = new LinearLayout(this);
        seg.setBackground(Ui.rounded(Pal.chip(), dp(24)));
        seg.setPadding(dp(4), dp(4), dp(4), dp(4));
        tabAnalyze = Ui.button(this, "Analyze a video", Pal.card(), Pal.text());
        tabMine = Ui.button(this, "My video", Pal.chip(), Pal.sub());
        seg.addView(tabAnalyze, new LinearLayout.LayoutParams(0, dp(42), 1f));
        seg.addView(tabMine, new LinearLayout.LayoutParams(0, dp(42), 1f));
        tabAnalyze.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { selectTab(true); } });
        tabMine.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { selectTab(false); } });
        tabs.addView(seg, new LinearLayout.LayoutParams(-1, -2));
        root.addView(tabs);

        scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(8), dp(16), dp(24));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        analyzePanel = buildAnalyzePanel();
        minePanel = buildMinePanel();
        body.addView(analyzePanel);
        body.addView(minePanel);

        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams pl = Ui.lp(-2, -2, dp(16));
        pl.gravity = Gravity.CENTER_HORIZONTAL;
        body.addView(progress, pl);

        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        body.addView(results);

        // ads
        FrameLayout adStrip = new FrameLayout(this);
        adStrip.setBackgroundColor(Pal.card());
        root.addView(adStrip, new LinearLayout.LayoutParams(-1, dp(52)));
        Ads.addBanner(this, adStrip);

        setContentView(root);
        selectTab(true);
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        c.setBackground(Ui.rounded(Pal.card(), dp(18)));
        c.setElevation(dp(1));
        return c;
    }

    private EditText field(String hint, boolean multi) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(Pal.sub());
        e.setTextColor(Pal.text());
        e.setTextSize(16);
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        e.setBackground(Ui.outline(Pal.field(), Pal.line(), dp(12), dp(1)));
        if (multi) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setMinLines(3);
            e.setGravity(Gravity.TOP | Gravity.START);
        } else {
            e.setSingleLine(true);
        }
        return e;
    }

    private LinearLayout buildAnalyzePanel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        LinearLayout c = card();
        c.addView(Ui.text(this, "Video link", 15, Pal.text(), true));
        c.addView(Ui.text(this, "YouTube, Shorts, TikTok or Facebook Reels (public videos)", 13, Pal.sub(), false));
        linkField = field("Paste a video link", false);
        linkField.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        linkField.setImeOptions(EditorInfo.IME_ACTION_GO);
        linkField.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int id, android.view.KeyEvent e) { analyze(); return true; }
        });
        c.addView(linkField, Ui.lp(-1, -2, dp(12)));

        LinearLayout row = new LinearLayout(this);
        TextView paste = Ui.button(this, "Paste", Pal.chip(), Pal.text());
        paste.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { pasteLink(); } });
        TextView go = Ui.button(this, "Analyze", Pal.ACCENT, Color.WHITE);
        go.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { analyze(); } });
        row.addView(paste, new LinearLayout.LayoutParams(0, dp(46), 1f));
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(0, dp(46), 2f);
        gl.leftMargin = dp(10);
        row.addView(go, gl);
        c.addView(row, Ui.lp(-1, -2, dp(12)));
        freeNote = Ui.text(this, "", 12, Pal.sub(), false);
        freeNote.setGravity(Gravity.CENTER_HORIZONTAL);
        c.addView(freeNote, Ui.lp(-1, -2, dp(8)));
        refreshFreeNote();

        // manual caption box (Facebook, or to add details)
        manualBox = new LinearLayout(this);
        manualBox.setOrientation(LinearLayout.VERTICAL);
        manualHint = Ui.text(this, "", 13, Pal.sub(), false);
        manualBox.addView(manualHint, Ui.lp(-1, -2, dp(14)));
        manualField = field("Paste the caption or description here", true);
        manualBox.addView(manualField, Ui.lp(-1, -2, dp(8)));
        TextView useCaption = Ui.button(this, "Analyze caption", Pal.ACCENT2, Color.WHITE);
        useCaption.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { analyzeManual(); } });
        manualBox.addView(useCaption, Ui.lp(-1, dp(46), dp(10)));
        manualBox.setVisibility(View.GONE);
        c.addView(manualBox);
        p.addView(c);

        c.addView(Ui.text(this, "Suggestions for", 13, Pal.sub(), true), Ui.lp(-2, -2, dp(16)));
        analyzeTargets = targetRow();
        c.addView(scrollRow(analyzeTargets), Ui.lp(-1, -2, dp(6)));

        recentBox = new LinearLayout(this);
        recentBox.setOrientation(LinearLayout.VERTICAL);
        p.addView(recentBox, Ui.lp(-1, -2, dp(12)));
        refreshRecent();
        return p;
    }

    private LinearLayout buildMinePanel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        LinearLayout c = card();
        c.addView(Ui.text(this, "Main topic", 15, Pal.text(), true));
        c.addView(Ui.text(this, "2–4 words people would search for, e.g. \"coconut sambol\"", 13, Pal.sub(), false));
        topicField = field("Main topic", false);
        c.addView(topicField, Ui.lp(-1, -2, dp(10)));
        c.addView(Ui.text(this, "What is your video about?", 15, Pal.text(), true), Ui.lp(-2, -2, dp(16)));
        aboutField = field("Describe it in a few sentences: what happens, what viewers learn", true);
        c.addView(aboutField, Ui.lp(-1, -2, dp(8)));
        c.addView(Ui.text(this, "Posting on", 13, Pal.sub(), true), Ui.lp(-2, -2, dp(16)));
        mineTargets = targetRow();
        c.addView(scrollRow(mineTargets), Ui.lp(-1, -2, dp(6)));
        TextView gen = Ui.button(this, "Generate", Pal.ACCENT, Color.WHITE);
        gen.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { generateMine(); } });
        c.addView(gen, Ui.lp(-1, dp(48), dp(16)));
        p.addView(c);
        return p;
    }

    private View scrollRow(LinearLayout row) {
        HorizontalScrollView h = new HorizontalScrollView(this);
        h.setHorizontalScrollBarEnabled(false);
        h.addView(row);
        return h;
    }

    private LinearLayout targetRow() {
        LinearLayout r = new LinearLayout(this);
        String[] labels = {"YouTube", "Shorts", "TikTok", "Reels"};
        for (int i = 0; i < labels.length; i++) {
            final int k = i;
            TextView t = Ui.button(this, labels[i], Pal.chip(), Pal.text());
            t.setMinHeight(dp(38));
            t.setTextSize(14);
            t.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { setTarget(k, true); } });
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, dp(38));
            l.rightMargin = dp(8);
            r.addView(t, l);
        }
        return r;
    }

    private void setTarget(int p, boolean regenerate) {
        targetPlatform = p;
        for (LinearLayout row : new LinearLayout[]{analyzeTargets, mineTargets}) {
            if (row == null) continue;
            for (int i = 0; i < row.getChildCount(); i++) {
                TextView t = (TextView) row.getChildAt(i);
                boolean on = i == p;
                t.setBackground(Ui.ripple(on ? Pal.ACCENT2 : Pal.chip(), dp(19)));
                t.setTextColor(on ? Color.WHITE : Pal.text());
            }
        }
        if (regenerate && results.getChildCount() > 0) {
            if (analyzePanel.getVisibility() == View.VISIBLE && lastInfo != null) showAnalysis(lastInfo);
            else if (minePanel.getVisibility() == View.VISIBLE) generateMine();
        }
    }

    private void selectTab(boolean analyze) {
        analyzePanel.setVisibility(analyze ? View.VISIBLE : View.GONE);
        minePanel.setVisibility(analyze ? View.GONE : View.VISIBLE);
        tabAnalyze.setBackground(Ui.ripple(analyze ? Pal.card() : Pal.chip(), dp(21)));
        tabAnalyze.setTextColor(analyze ? Pal.text() : Pal.sub());
        tabMine.setBackground(Ui.ripple(!analyze ? Pal.card() : Pal.chip(), dp(21)));
        tabMine.setTextColor(!analyze ? Pal.text() : Pal.sub());
        results.removeAllViews();
        setTarget(targetPlatform, false);
    }

    // ================================================================== actions

    private void pasteLink() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            String url = Fetcher.findUrl(t == null ? "" : t.toString());
            linkField.setText(url.length() > 0 ? url : (t == null ? "" : t.toString()));
        } else {
            toast("Clipboard is empty. Copy a video link first.");
        }
    }

    private void hideKeyboard() {
        InputMethodManager im = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null && getCurrentFocus() != null) im.hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
    }

    private void analyze() {
        hideKeyboard();
        final String url = Fetcher.findUrl(linkField.getText().toString());
        if (url.length() == 0) { toast("Paste a YouTube, TikTok or Facebook link."); return; }
        linkField.setText(url);
        int kind = Fetcher.detect(url);
        if (kind == Fetcher.UNKNOWN) { toast("This link isn't from YouTube, TikTok or Facebook."); return; }
        String id = Fetcher.youTubeId(url);
        Gate.request(this, id.length() > 0 ? "yt:" + id : url, new Runnable() {
            @Override public void run() { startAnalyze(url); refreshFreeNote(); }
        });
    }

    private void refreshFreeNote() {
        if (freeNote == null) return;
        int left = Gate.freeLeft(this);
        freeNote.setText(left > 0 ? left + " free analysis left today" : "Free analysis used today · next ones unlock with a short ad");
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshFreeNote();
    }

    private void startAnalyze(final String url) {
        int pf = Fetcher.detect(url);
        if (pf == Fetcher.SHORTS) setTarget(TextKit.SHORTS, false);
        else if (pf == Fetcher.YOUTUBE) setTarget(TextKit.YOUTUBE, false);
        else if (pf == Fetcher.TIKTOK) setTarget(TextKit.TIKTOK, false);
        else if (pf == Fetcher.FACEBOOK) setTarget(TextKit.REELS, false);
        similarToken++;
        results.removeAllViews();
        manualBox.setVisibility(View.GONE);
        progress.setVisibility(View.VISIBLE);
        new Thread(new Runnable() {
            @Override public void run() {
                final Fetcher.VideoInfo info = Fetcher.fetch(MainActivity.this, url, ytKey(MainActivity.this));
                ui.post(new Runnable() { @Override public void run() { onFetched(info); } });
            }
        }).start();
    }

    private void onFetched(Fetcher.VideoInfo info) {
        progress.setVisibility(View.GONE);
        if (isFinishing()) return;
        if (info.error != null) {
            results.addView(messageCard("Couldn't read this video", info.error
                    + "\n\nYou can still paste its caption or description below and analyze that."));
            showManual("Paste the caption or description:", info);
            return;
        }
        addRecent(info.url);
        if (info.manualOnly) {
            showManual("Facebook doesn't share reel captions with apps. Open the reel, copy its caption, then paste it here.", info);
            final String u = info.url;
            TextView open = Ui.button(this, "Open the reel", Pal.chip(), Pal.text());
            open.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); } catch (Exception e) { toast("Couldn't open the link."); }
                }
            });
            results.addView(open, Ui.lp(-1, dp(46), 0));
            return;
        }
        showAnalysis(info);
    }

    private void showManual(String hint, Fetcher.VideoInfo info) {
        lastInfo = info;
        manualHint.setText(hint);
        manualBox.setVisibility(View.VISIBLE);
        manualField.requestFocus();
    }

    private void analyzeManual() {
        hideKeyboard();
        String text = manualField.getText().toString().trim();
        if (text.length() == 0) { toast("Paste the caption first."); return; }
        Fetcher.VideoInfo info = lastInfo != null ? lastInfo : new Fetcher.VideoInfo();
        info.description = text;
        if (info.title == null || info.title.length() == 0) {
            String first = text.split("\\n")[0];
            info.title = first.length() > 100 ? first.substring(0, 100) : first;
        }
        info.manualOnly = false;
        info.error = null;
        showAnalysis(info);
    }

    private void showAnalysis(Fetcher.VideoInfo info) {
        lastInfo = info;
        results.removeAllViews();
        results.addView(videoCard(info), Ui.lp(-1, -2, dp(4)));
        if (info.basicOnly) {
            results.addView(messageCard("Basic YouTube details only",
                    "Without a YouTube API key, YouTube shares only the title and channel. For better results, paste the video's description in the box above and tap Analyze caption."), Ui.lp(-1, -2, dp(12)));
            manualHint.setText("Optional: paste the video's description for a fuller summary and better tags.");
            manualBox.setVisibility(View.VISIBLE);
        }
        TextKit.Result r = TextKit.generate(info.title, info.description, info.tags, targetPlatform);
        renderResult(r, info);
        similarToken++;
        if ((info.platform == Fetcher.YOUTUBE || info.platform == Fetcher.SHORTS) && !info.basicOnly && ytKey(this).length() > 0) {
            // Before the "Copy everything" row and the note under it
            results.addView(similarCard(info, r.keywords), Math.max(0, results.getChildCount() - 2), Ui.lp(-1, -2, dp(12)));
        }
        scroll.post(new Runnable() { @Override public void run() { scroll.smoothScrollTo(0, results.getTop() - dp(8)); } });
    }

    private void generateMine() {
        hideKeyboard();
        String topic = topicField.getText().toString().trim();
        String about = aboutField.getText().toString().trim();
        if (topic.length() == 0 && about.length() == 0) { toast("Enter a main topic or describe your video."); return; }
        lastInfo = null;
        similarToken++;
        results.removeAllViews();
        TextKit.Result r = TextKit.generate(topic, about, null, topic, targetPlatform);
        renderResult(r, null);
        scroll.post(new Runnable() { @Override public void run() { scroll.smoothScrollTo(0, results.getTop() - dp(8)); } });
    }

    // ================================================================== result cards

    private View videoCard(Fetcher.VideoInfo info) {
        LinearLayout c = card();
        if (info.thumbnail != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(info.thumbnail);
            iv.setAdjustViewBounds(true);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setClipToOutline(true);
            iv.setBackground(Ui.rounded(Pal.chip(), dp(12)));
            c.addView(iv, new LinearLayout.LayoutParams(-1, dp(190)));
        }
        String[] pn = {"YouTube", "YouTube Shorts", "TikTok", "Facebook"};
        String plat = info.platform >= 0 && info.platform < pn.length ? pn[info.platform] : "Video";
        TextView chip = Ui.text(this, plat, 12, Color.WHITE, true);
        chip.setPadding(dp(10), dp(3), dp(10), dp(3));
        chip.setBackground(Ui.rounded(Pal.ACCENT, dp(10)));
        LinearLayout.LayoutParams cl = Ui.lp(-2, -2, dp(12));
        c.addView(chip, cl);
        if (info.title.length() > 0) c.addView(Ui.text(this, info.title, 17, Pal.text(), true), Ui.lp(-1, -2, dp(8)));
        if (info.channel.length() > 0) c.addView(Ui.text(this, info.channel, 14, Pal.sub(), false), Ui.lp(-1, -2, dp(4)));
        ArrayList<String> stats = new ArrayList<String>();
        if (info.views >= 0) stats.add(Fetcher.count(info.views) + " views");
        if (info.likes >= 0) stats.add(Fetcher.count(info.likes) + " likes");
        if (info.comments >= 0) stats.add(Fetcher.count(info.comments) + " comments");
        if (info.duration.length() > 0) stats.add(info.duration);
        if (info.published.length() > 0) stats.add(info.published);
        if (!stats.isEmpty()) c.addView(Ui.text(this, TextUtils.join("  ·  ", stats), 13, Pal.sub(), false), Ui.lp(-1, -2, dp(6)));
        return c;
    }

    /** "Popular in this niche": 5 high-view YouTube videos found from this video's keywords. Loads in the background. */
    private View similarCard(final Fetcher.VideoInfo info, final List<String> keywords) {
        final LinearLayout c = card();
        c.addView(Ui.text(this, "Popular in this niche", 15, Pal.text(), true));
        final TextView sub = Ui.text(this, "Finding top videos on YouTube…", 13, Pal.sub(), false);
        c.addView(sub, Ui.lp(-1, -2, dp(4)));
        final ProgressBar pb = new ProgressBar(this);
        LinearLayout.LayoutParams pl = Ui.lp(dp(28), dp(28), dp(10));
        pl.gravity = Gravity.CENTER_HORIZONTAL;
        c.addView(pb, pl);
        final int token = similarToken;
        final boolean shorts = info.platform == Fetcher.SHORTS;
        final String excludeId = Fetcher.youTubeId(info.url);
        final String key = ytKey(this);
        final List<String> kw = new ArrayList<String>(keywords);
        new Thread(new Runnable() {
            @Override public void run() {
                final Similar.Outcome o = Similar.find(MainActivity.this, key, excludeId, kw, shorts);
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (isFinishing() || token != similarToken) return;
                        c.removeView(pb);
                        if (o.error != null) { sub.setText(o.error); return; }
                        sub.setText("Most-viewed " + (shorts ? "Shorts" : "videos") + " from the last 2 years for \"" + o.query + "\". Tap to watch.");
                        int n = 1;
                        for (Similar.Item it : o.items) c.addView(similarRow(it, n++), Ui.lp(-1, -2, dp(10)));
                    }
                });
            }
        }).start();
        return c;
    }

    private View similarRow(final Similar.Item it, int rank) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(8), dp(8), dp(8));
        row.setBackground(Ui.ripple(Pal.field(), dp(12)));
        FrameLayout thumbBox = new FrameLayout(this);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setClipToOutline(true);
        iv.setBackground(Ui.rounded(Pal.chip(), dp(8)));
        if (it.thumb != null) iv.setImageBitmap(it.thumb);
        thumbBox.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        TextView num = Ui.text(this, String.valueOf(rank), 11, Color.WHITE, true);
        num.setPadding(dp(6), dp(1), dp(6), dp(1));
        num.setBackground(Ui.rounded(Pal.ACCENT, dp(6)));
        FrameLayout.LayoutParams nl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        nl.setMargins(dp(4), dp(4), 0, 0);
        thumbBox.addView(num, nl);
        if (it.duration.length() > 0) {
            TextView d = Ui.text(this, it.duration, 10, Color.WHITE, true);
            d.setPadding(dp(4), 0, dp(4), 0);
            d.setBackground(Ui.rounded(0xCC000000, dp(4)));
            FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            dl.setMargins(0, 0, dp(4), dp(4));
            thumbBox.addView(d, dl);
        }
        row.addView(thumbBox, new LinearLayout.LayoutParams(dp(120), dp(68)));
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(dp(10), 0, 0, 0);
        TextView t = Ui.text(this, it.title, 14, Pal.text(), true);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(t);
        ArrayList<String> meta = new ArrayList<String>();
        if (it.views >= 0) meta.add(Fetcher.count(it.views) + " views");
        String age = Similar.age(it.published);
        if (age.length() > 0) meta.add(age);
        TextView m1 = Ui.text(this, it.channel, 12, Pal.sub(), false);
        m1.setSingleLine(true);
        m1.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(m1, Ui.lp(-1, -2, dp(2)));
        text.addView(Ui.text(this, TextUtils.join("  ·  ", meta), 12, Pal.ACCENT, true), Ui.lp(-1, -2, dp(1)));
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(it.url()))); } catch (Exception e) { toast("Couldn't open YouTube."); }
            }
        });
        row.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) { linkField.setText(it.url()); analyze(); return true; }
        });
        TextView an = Ui.text(this, "Analyze", 13, Pal.ACCENT, true);
        an.setPadding(dp(8), dp(6), dp(4), dp(6));
        an.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { linkField.setText(it.url()); analyze(); }
        });
        row.addView(an);
        return row;
    }

    private View messageCard(String title, String msg) {
        LinearLayout c = card();
        c.setBackground(Ui.outline(Pal.card(), Pal.ACCENT, dp(18), dp(1)));
        c.addView(Ui.text(this, title, 15, Pal.text(), true));
        c.addView(Ui.text(this, msg, 14, Pal.sub(), false), Ui.lp(-1, -2, dp(6)));
        return c;
    }

    private void renderResult(final TextKit.Result r, Fetcher.VideoInfo info) {
        final int p = targetPlatform;
        if (r.summary.length() > 0) results.addView(section("Summary", r.summary, r.summary), Ui.lp(-1, -2, dp(12)));
        if (info != null && (!info.tags.isEmpty() || !r.originalHashtags.isEmpty())) {
            ArrayList<String> orig = new ArrayList<String>(info.tags);
            orig.addAll(r.originalHashtags);
            String o = TextUtils.join(", ", orig);
            results.addView(section("Creator's own tags", o, o), Ui.lp(-1, -2, dp(12)));
        }
        results.addView(titlesSection(r.titles, p), Ui.lp(-1, -2, dp(12)));
        results.addView(section(p == TextKit.YOUTUBE || p == TextKit.SHORTS ? "Description" : "Caption", r.description, r.description), Ui.lp(-1, -2, dp(12)));
        if (p == TextKit.YOUTUBE || p == TextKit.SHORTS) {
            String tags = TextUtils.join(", ", r.tags);
            results.addView(section("Tags (paste into YouTube Studio)", tags, tags), Ui.lp(-1, -2, dp(12)));
        }
        String hs = TextUtils.join(" ", r.hashtags);
        results.addView(section("Hashtags", hs, hs), Ui.lp(-1, -2, dp(12)));
        if (!r.keywords.isEmpty()) {
            String k = TextUtils.join(", ", r.keywords);
            results.addView(section("Keywords", k, k), Ui.lp(-1, -2, dp(12)));
        }
        LinearLayout row = new LinearLayout(this);
        TextView all = Ui.button(this, "Copy everything", Pal.ACCENT, Color.WHITE);
        final String everything = everything(r, p);
        all.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { copy("All suggestions", everything); } });
        TextView share = Ui.button(this, "Share", Pal.chip(), Pal.text());
        share.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent s = new Intent(Intent.ACTION_SEND);
                s.setType("text/plain");
                s.putExtra(Intent.EXTRA_TEXT, everything + "\n\nMade with TagLens");
                startActivity(Intent.createChooser(s, "Share suggestions"));
            }
        });
        row.addView(all, new LinearLayout.LayoutParams(0, dp(48), 2f));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, dp(48), 1f);
        sl.leftMargin = dp(10);
        row.addView(share, sl);
        results.addView(row, Ui.lp(-1, -2, dp(16)));
        results.addView(Ui.text(this, "Suggestions are generated from keywords and templates. Check them before you post.", 12, Pal.sub(), false), Ui.lp(-1, -2, dp(10)));
    }

    private String everything(TextKit.Result r, int p) {
        StringBuilder b = new StringBuilder();
        if (r.summary.length() > 0) b.append("SUMMARY\n").append(r.summary).append("\n\n");
        b.append("TITLE IDEAS\n");
        for (String t : r.titles) b.append("• ").append(t).append("\n");
        b.append("\n").append(p <= TextKit.SHORTS ? "DESCRIPTION" : "CAPTION").append("\n").append(r.description).append("\n\n");
        if (p <= TextKit.SHORTS) b.append("TAGS\n").append(TextUtils.join(", ", r.tags)).append("\n\n");
        b.append("HASHTAGS\n").append(TextUtils.join(" ", r.hashtags));
        return b.toString();
    }

    private View section(final String title, String body, final String copyText) {
        LinearLayout c = card();
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(this, title, 15, Pal.text(), true), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView copy = Ui.text(this, "Copy", 14, Pal.ACCENT, true);
        copy.setPadding(dp(12), dp(6), dp(12), dp(6));
        copy.setBackground(Ui.ripple(Pal.chip(), dp(14)));
        copy.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { copy(title, copyText); } });
        head.addView(copy);
        c.addView(head);
        TextView t = Ui.text(this, body, 15, Pal.text(), false);
        t.setTextIsSelectable(true);
        t.setLineSpacing(0, 1.15f);
        c.addView(t, Ui.lp(-1, -2, dp(8)));
        return c;
    }

    private View titlesSection(List<String> titles, int p) {
        LinearLayout c = card();
        c.addView(Ui.text(this, p == TextKit.YOUTUBE ? "Title ideas" : "Title / hook ideas", 15, Pal.text(), true));
        for (final String t : titles) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(10), dp(8), dp(10));
            row.setBackground(Ui.ripple(Pal.field(), dp(12)));
            TextView tv = Ui.text(this, t, 15, Pal.text(), false);
            row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView len = Ui.text(this, String.valueOf(t.length()), 12, Pal.sub(), false);
            len.setPadding(dp(8), 0, dp(8), 0);
            row.addView(len);
            TextView cp = Ui.text(this, "Copy", 13, Pal.ACCENT, true);
            cp.setPadding(dp(8), dp(4), dp(8), dp(4));
            row.addView(cp);
            row.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { copy("Title", t); } });
            c.addView(row, Ui.lp(-1, -2, dp(8)));
        }
        return c;
    }

    // ================================================================== recent links

    private List<String> recent() {
        ArrayList<String> out = new ArrayList<String>();
        try {
            JSONArray a = new JSONArray(prefs.getString("recent", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) { }
        return out;
    }

    private void addRecent(String url) {
        List<String> r = recent();
        r.remove(url);
        r.add(0, url);
        while (r.size() > 8) r.remove(r.size() - 1);
        prefs.edit().putString("recent", new JSONArray(r).toString()).apply();
        refreshRecent();
    }

    private void refreshRecent() {
        if (recentBox == null) return;
        recentBox.removeAllViews();
        List<String> r = recent();
        if (r.isEmpty()) return;
        recentBox.addView(Ui.text(this, "Recent", 13, Pal.sub(), true));
        for (final String u : r) {
            TextView t = Ui.text(this, u, 14, Pal.text(), false);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            t.setPadding(dp(12), dp(10), dp(12), dp(10));
            t.setBackground(Ui.ripple(Pal.card(), dp(12)));
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { linkField.setText(u); analyze(); }
            });
            recentBox.addView(t, Ui.lp(-1, -2, dp(6)));
        }
    }

    // ================================================================== misc

    private void copy(String label, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, text));
        toast(label + " copied");
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private void showHelp() {
        AlertDialog.Builder b = new AlertDialog.Builder(this, Pal.dialog())
                .setTitle("How TagLens works")
                .setMessage("ANALYZE A VIDEO\n"
                        + "Paste a public YouTube, Shorts, TikTok or Facebook Reels link, or share a video to TagLens from the YouTube or TikTok app. "
                        + "TagLens reads the video's public details and suggests a summary, titles, a description, tags and hashtags.\n\n"
                        + "• YouTube and TikTok: details are read automatically.\n"
                        + "• Facebook: Facebook doesn't share captions with apps, so open the reel, copy the caption and paste it.\n\n"
                        + "• Popular in this niche: for YouTube videos, TagLens also shows 5 of the most-viewed videos on the same topic from the last 2 years. Tap one to watch it, or Analyze to study it.\n\n"
                        + "FREE AND AD-SUPPORTED\n"
                        + "Your first video analysis each day is free. After that, a short video ad unlocks each new video. Videos you've already analyzed today open without an ad, and My video is always free.\n\n"
                        + "MY VIDEO\n"
                        + "Type your main topic and what your video is about, pick where you'll post it, and tap Generate.\n\n"
                        + "Suggestions are made on your phone from keywords and proven templates, not by AI. Always check them before posting, "
                        + "and only use them for your own videos.\n\n"
                        + "Privacy: TagLens has no account. Links you analyze are sent only to YouTube or TikTok to read public details. "
                        + "Ads are provided by Start.io.\n\n"
                        + "Contact: karlp1724@gmail.com")
                .setPositiveButton("OK", null)
                .setNeutralButton("Privacy policy", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_URL))); }
                        catch (Exception e) { toast(PRIVACY_URL); }
                    }
                });
        if (Ads.needsConsent(this)) {
            b.setNegativeButton("Ad choices", new android.content.DialogInterface.OnClickListener() {
                @Override public void onClick(android.content.DialogInterface d, int w) { Ads.showConsentDialog(MainActivity.this); }
            });
        }
        b.show();
    }
}
