package com.karlp1724.taglens;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Gets public video details through official endpoints only (YouTube Data API / oEmbed, TikTok oEmbed). Call off the UI thread. */
public final class Fetcher {
    private Fetcher() { }

    public static final int UNKNOWN = -1, YOUTUBE = 0, SHORTS = 1, TIKTOK = 2, FACEBOOK = 3;

    public static class VideoInfo {
        public int platform = UNKNOWN;
        public String url = "", title = "", description = "", channel = "", thumbnailUrl = "";
        public List<String> tags = new ArrayList<String>();
        public long views = -1, likes = -1, comments = -1;
        public String duration = "", published = "";
        public boolean manualOnly;          // Facebook: user pastes the caption
        public boolean basicOnly;           // YouTube without API key: oEmbed (no description/tags)
        public String error;
        public Bitmap thumbnail;
    }

    private static final Pattern URL_IN_TEXT = Pattern.compile("https?://[^\\s<>\"]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern YT_ID = Pattern.compile("(?:v=|youtu\\.be/|/shorts/|/embed/|/live/)([A-Za-z0-9_-]{11})");

    /** First link in shared or pasted text. */
    public static String findUrl(String text) {
        if (text == null) return "";
        Matcher m = URL_IN_TEXT.matcher(text);
        if (m.find()) return m.group().replaceAll("[).,!?]+$", "");
        String t = text.trim();
        if (t.matches("(?i)(www\\.|m\\.|vm\\.|vt\\.)?(youtube\\.com|youtu\\.be|tiktok\\.com|facebook\\.com|fb\\.watch)/\\S+")) return "https://" + t;
        return "";
    }

    static final String QUOTA = "YouTube's daily limit for TagLens has been reached. Try again tomorrow.";

    /** The 11-character YouTube video ID in a link, or "". */
    public static String youTubeId(String url) {
        Matcher m = YT_ID.matcher(url == null ? "" : url);
        return m.find() ? m.group(1) : "";
    }

    public static int detect(String url) {
        String u = url.toLowerCase(Locale.ROOT);
        if (u.contains("youtube.com/shorts/")) return SHORTS;
        if (u.contains("youtube.com") || u.contains("youtu.be")) return YOUTUBE;
        if (u.contains("tiktok.com")) return TIKTOK;
        if (u.contains("facebook.com") || u.contains("fb.watch") || u.contains("fb.com")) return FACEBOOK;
        return UNKNOWN;
    }

    public static VideoInfo fetch(Context ctx, String rawUrl, String apiKey) {
        VideoInfo v = new VideoInfo();
        v.url = findUrl(rawUrl);
        v.platform = detect(v.url);
        try {
            switch (v.platform) {
                case YOUTUBE:
                case SHORTS:
                    fetchYouTube(ctx, v, apiKey);
                    break;
                case TIKTOK:
                    fetchTikTok(v);
                    break;
                case FACEBOOK:
                    v.manualOnly = true;
                    break;
                default:
                    v.error = "This link isn't from YouTube, TikTok or Facebook.";
            }
        } catch (Exception e) {
            v.error = friendly(e);
        }
        if (v.thumbnailUrl.length() > 0) {
            try { v.thumbnail = downloadBitmap(v.thumbnailUrl); } catch (Exception ignored) { }
        }
        return v;
    }

    // ------------------------------------------------------------------ YouTube

    private static void fetchYouTube(Context ctx, VideoInfo v, String apiKey) throws Exception {
        Matcher m = YT_ID.matcher(v.url);
        if (!m.find()) throw new IllegalArgumentException("Couldn't find the video ID in this YouTube link.");
        String id = m.group(1);
        if (apiKey != null && apiKey.length() > 0) {
            String api = "https://www.googleapis.com/youtube/v3/videos?part=snippet,statistics,contentDetails&id=" + id + "&key=" + apiKey;
            String[] cert = appCert(ctx);
            JSONObject root = new JSONObject(get(api, new String[]{"X-Android-Package", ctx.getPackageName(), "X-Android-Cert", cert[0]}));
            JSONArray items = root.optJSONArray("items");
            if (items == null || items.length() == 0) throw new IllegalStateException("Video not found. It may be private or removed.");
            JSONObject it = items.getJSONObject(0);
            JSONObject sn = it.getJSONObject("snippet");
            v.title = sn.optString("title");
            v.description = sn.optString("description");
            v.channel = sn.optString("channelTitle");
            v.published = sn.optString("publishedAt", "").length() >= 10 ? sn.optString("publishedAt").substring(0, 10) : "";
            JSONArray tags = sn.optJSONArray("tags");
            if (tags != null) for (int i = 0; i < tags.length(); i++) v.tags.add(tags.getString(i));
            JSONObject th = sn.optJSONObject("thumbnails");
            if (th != null) {
                for (String q : new String[]{"high", "medium", "default"}) {
                    if (th.has(q)) { v.thumbnailUrl = th.getJSONObject(q).optString("url"); break; }
                }
            }
            JSONObject st = it.optJSONObject("statistics");
            if (st != null) {
                v.views = st.optLong("viewCount", -1);
                v.likes = st.optLong("likeCount", -1);
                v.comments = st.optLong("commentCount", -1);
            }
            JSONObject cd = it.optJSONObject("contentDetails");
            if (cd != null) v.duration = isoDuration(cd.optString("duration"));
        } else {
            JSONObject o = new JSONObject(get("https://www.youtube.com/oembed?format=json&url="
                    + URLEncoder.encode("https://www.youtube.com/watch?v=" + id, "UTF-8"), null));
            v.title = o.optString("title");
            v.channel = o.optString("author_name");
            v.thumbnailUrl = o.optString("thumbnail_url");
            v.basicOnly = true;
        }
    }

    // ------------------------------------------------------------------ TikTok

    private static void fetchTikTok(VideoInfo v) throws Exception {
        String url = v.url;
        if (url.contains("vm.tiktok.com") || url.contains("vt.tiktok.com") || url.contains("/t/")) url = resolve(url);
        JSONObject o = new JSONObject(get("https://www.tiktok.com/oembed?url=" + URLEncoder.encode(url, "UTF-8"), null));
        v.title = o.optString("title");                     // TikTok's caption, including hashtags
        v.description = v.title;
        String handle = o.optString("author_unique_id");
        v.channel = o.optString("author_name") + (handle.length() > 0 ? "  @" + handle : "");
        v.thumbnailUrl = o.optString("thumbnail_url");
        if (v.title.length() == 0) throw new IllegalStateException("TikTok didn't return this video. It may be private.");
    }

    // ------------------------------------------------------------------ HTTP

    private static HttpURLConnection open(String url, String[] headers) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "TagLens/1.0 (Android)");
        c.setRequestProperty("Accept", "application/json");
        if (headers != null) for (int i = 0; i + 1 < headers.length; i += 2) c.setRequestProperty(headers[i], headers[i + 1]);
        return c;
    }

    static String get(String url, String[] headers) throws Exception {
        HttpURLConnection c = open(url, headers);
        try {
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String body = in == null ? "" : new String(readAll(in), "UTF-8");
            if (code == 403 && url.contains("googleapis") && (body.contains("quotaExceeded") || body.contains("dailyLimitExceeded")))
                throw new IllegalStateException(QUOTA);
            if (code == 403 && url.contains("googleapis")) throw new IllegalStateException("YouTube API key problem (check the key and its Android restriction).");
            if (code == 404 || code == 400) throw new IllegalStateException("Video not found. Check that the link is public and complete.");
            if (code >= 400) throw new IllegalStateException("The site answered with error " + code + ". Try again later.");
            return body;
        } finally {
            c.disconnect();
        }
    }

    private static String resolve(String url) throws Exception {
        HttpURLConnection c = open(url, null);
        try {
            c.getResponseCode();
            return c.getURL().toString();
        } finally {
            c.disconnect();
        }
    }

    static Bitmap downloadBitmap(String url) throws Exception {
        HttpURLConnection c = open(url, null);
        try {
            byte[] b = readAll(c.getInputStream());
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(b, 0, b.length, o);
            int s = 1;
            while (o.outWidth / (s * 2) >= 720) s *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = s;
            return BitmapFactory.decodeByteArray(b, 0, b.length, o2);
        } finally {
            c.disconnect();
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toByteArray();
    }

    // ------------------------------------------------------------------ helpers

    /** SHA-1 of the app's signing certificate (uppercase hex), for an Android-restricted API key. */
    @SuppressWarnings("deprecation")
    static String[] appCert(Context ctx) {
        try {
            PackageManager pm = ctx.getPackageManager();
            Signature[] sigs;
            if (Build.VERSION.SDK_INT >= 28) {
                PackageInfo pi = pm.getPackageInfo(ctx.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
                sigs = pi.signingInfo.getApkContentsSigners();
            } else {
                sigs = pm.getPackageInfo(ctx.getPackageName(), PackageManager.GET_SIGNATURES).signatures;
            }
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest(sigs[0].toByteArray());
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format(Locale.ROOT, "%02X", x));
            return new String[]{b.toString()};
        } catch (Exception e) {
            return new String[]{""};
        }
    }

    static String isoDuration(String iso) {
        Matcher m = Pattern.compile("PT(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?").matcher(iso == null ? "" : iso);
        if (!m.matches()) return "";
        int h = m.group(1) == null ? 0 : Integer.parseInt(m.group(1));
        int mi = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
        int s = m.group(3) == null ? 0 : Integer.parseInt(m.group(3));
        return h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, mi, s) : String.format(Locale.ROOT, "%d:%02d", mi, s);
    }

    static String friendly(Exception e) {
        String m = e.getMessage();
        if (e instanceof java.net.UnknownHostException) return "No internet connection.";
        if (e instanceof java.net.SocketTimeoutException) return "The site took too long to answer. Try again.";
        return m == null ? "Something went wrong. Try again." : m;
    }

    public static String count(long n) {
        if (n < 0) return "";
        if (n >= 1_000_000_000L) return String.format(Locale.ROOT, "%.1fB", n / 1e9);
        if (n >= 1_000_000L) return String.format(Locale.ROOT, "%.1fM", n / 1e6);
        if (n >= 10_000L) return String.format(Locale.ROOT, "%.0fK", n / 1e3);
        if (n >= 1_000L) return String.format(Locale.ROOT, "%.1fK", n / 1e3);
        return String.valueOf(n);
    }
}
