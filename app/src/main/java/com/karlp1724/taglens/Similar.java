package com.karlp1724.taglens;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/** Finds high-view YouTube videos in the same niche (YouTube Data API search + videos). Call off the UI thread. */
final class Similar {
    private Similar() { }

    static final int COUNT = 5;
    private static final long CACHE_MS = 3L * 24 * 3600 * 1000;      // a search costs 100 API units, so reuse results for 3 days
    private static final long WINDOW_MS = 2L * 365 * 24 * 3600 * 1000; // only videos from the last 2 years
    private static final Map<String, List<Item>> memory = new HashMap<String, List<Item>>();

    static class Item {
        String id = "", title = "", channel = "", channelId = "", thumbUrl = "", published = "", duration = "";
        long views = -1;
        Bitmap thumb;
        String url() { return "https://www.youtube.com/watch?v=" + id; }
    }

    static class Outcome {
        List<Item> items = new ArrayList<Item>();
        String query = "";
        String error;
    }

    /** Builds a short search phrase from the analysis keywords (best keywords first). */
    static String query(List<String> keywords) {
        List<String> words = new ArrayList<String>();
        Set<String> seen = new HashSet<String>();
        for (String k : keywords) {
            for (String w : k.toLowerCase(Locale.ROOT).split("\\s+")) {
                if (w.length() < 2 || seen.contains(w)) continue;
                seen.add(w);
                words.add(w);
            }
            if (words.size() >= 4) break;
        }
        while (words.size() > 5) words.remove(words.size() - 1);
        return android.text.TextUtils.join(" ", words);
    }

    static Outcome find(Context ctx, String apiKey, String excludeId, List<String> keywords, boolean shorts) {
        Outcome out = new Outcome();
        if (keywords == null || keywords.isEmpty()) { out.error = "Not enough keywords to search this niche."; return out; }
        String q = query(keywords);
        out.query = q;
        try {
            List<Item> items = cached(ctx, q, shorts);
            if (items == null) {
                items = search(ctx, apiKey, q, shorts);
                if (items.size() < COUNT && keywords.size() > 0) {            // too narrow: widen to the main keyword
                    String q2 = query(keywords.subList(0, 1));
                    if (!q2.equals(q)) {
                        List<Item> more = search(ctx, apiKey, q2, shorts);
                        Set<String> ids = new HashSet<String>();
                        for (Item i : items) ids.add(i.id);
                        for (Item i : more) if (!ids.contains(i.id)) items.add(i);
                        sortByViews(items);
                    }
                }
                store(ctx, q, shorts, items);
            }
            Set<String> channels = new HashSet<String>();
            for (Item i : items) {
                if (i.id.equals(excludeId)) continue;
                if (!channels.add(i.channelId)) continue;                      // one video per channel, for variety
                out.items.add(i);
                if (out.items.size() >= COUNT) break;
            }
            for (Item i : out.items) {
                if (i.thumb == null && i.thumbUrl.length() > 0) {
                    try { i.thumb = Fetcher.downloadBitmap(i.thumbUrl); } catch (Exception ignored) { }
                }
            }
            if (out.items.isEmpty()) out.error = "No popular videos found for \"" + q + "\".";
        } catch (QuotaException e) {
            out.error = "TagLens has used today's YouTube search limit. Popular videos will be back tomorrow.";
        } catch (Exception e) {
            out.error = "Couldn't load popular videos. " + Fetcher.friendly(e);
        }
        return out;
    }

    private static List<Item> search(Context ctx, String key, String q, boolean shorts) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        String after = f.format(new Date(System.currentTimeMillis() - WINDOW_MS));
        String url = "https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&order=viewCount&maxResults=25"
                + "&safeSearch=moderate&publishedAfter=" + URLEncoder.encode(after, "UTF-8")
                + (shorts ? "&videoDuration=short" : "")
                + "&q=" + URLEncoder.encode(q, "UTF-8") + "&key=" + key;
        JSONObject root = new JSONObject(get(ctx, url));
        JSONArray arr = root.optJSONArray("items");
        List<Item> items = new ArrayList<Item>();
        StringBuilder ids = new StringBuilder();
        if (arr == null) return items;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject it = arr.getJSONObject(i);
            JSONObject idObj = it.optJSONObject("id");
            JSONObject sn = it.optJSONObject("snippet");
            if (idObj == null || sn == null || !idObj.has("videoId")) continue;
            Item x = new Item();
            x.id = idObj.optString("videoId");
            x.title = html(sn.optString("title"));
            x.channel = html(sn.optString("channelTitle"));
            x.channelId = sn.optString("channelId");
            x.published = sn.optString("publishedAt");
            JSONObject th = sn.optJSONObject("thumbnails");
            if (th != null) for (String k : new String[]{"medium", "high", "default"}) {
                if (th.has(k)) { x.thumbUrl = th.getJSONObject(k).optString("url"); break; }
            }
            items.add(x);
            if (ids.length() > 0) ids.append(',');
            ids.append(x.id);
        }
        if (items.isEmpty()) return items;
        // Real view counts (1 API unit)
        JSONObject stats = new JSONObject(get(ctx, "https://www.googleapis.com/youtube/v3/videos?part=statistics,contentDetails&id="
                + ids + "&key=" + key));
        JSONArray sa = stats.optJSONArray("items");
        Map<String, JSONObject> byId = new HashMap<String, JSONObject>();
        if (sa != null) for (int i = 0; i < sa.length(); i++) byId.put(sa.getJSONObject(i).optString("id"), sa.getJSONObject(i));
        for (Item x : items) {
            JSONObject o = byId.get(x.id);
            if (o == null) continue;
            JSONObject st = o.optJSONObject("statistics");
            if (st != null) x.views = st.optLong("viewCount", -1);
            JSONObject cd = o.optJSONObject("contentDetails");
            if (cd != null) x.duration = Fetcher.isoDuration(cd.optString("duration"));
        }
        sortByViews(items);
        return items;
    }

    private static void sortByViews(List<Item> items) {
        Collections.sort(items, new Comparator<Item>() {
            @Override public int compare(Item a, Item b) { return Long.compare(b.views, a.views); }
        });
    }

    static class QuotaException extends Exception { }

    private static String get(Context ctx, String url) throws Exception {
        try {
            return Fetcher.get(url, new String[]{"X-Android-Package", ctx.getPackageName(), "X-Android-Cert", Fetcher.appCert(ctx)[0]});
        } catch (IllegalStateException e) {
            if (Fetcher.QUOTA.equals(e.getMessage())) throw new QuotaException();
            throw e;
        }
    }

    // ------------------------------------------------------------------ cache

    private static String cacheKey(String q, boolean shorts) { return (shorts ? "s:" : "v:") + q; }

    private static List<Item> cached(Context ctx, String q, boolean shorts) {
        String k = cacheKey(q, shorts);
        List<Item> mem = memory.get(k);
        if (mem != null) return new ArrayList<Item>(mem);
        SharedPreferences p = ctx.getSharedPreferences("similar", Context.MODE_PRIVATE);
        String raw = p.getString(k, null);
        if (raw == null) return null;
        try {
            JSONObject o = new JSONObject(raw);
            if (System.currentTimeMillis() - o.optLong("t") > CACHE_MS) return null;
            JSONArray a = o.getJSONArray("items");
            List<Item> items = new ArrayList<Item>();
            for (int i = 0; i < a.length(); i++) {
                JSONObject j = a.getJSONObject(i);
                Item x = new Item();
                x.id = j.optString("id"); x.title = j.optString("title"); x.channel = j.optString("channel");
                x.channelId = j.optString("channelId"); x.thumbUrl = j.optString("thumb");
                x.published = j.optString("published"); x.duration = j.optString("duration"); x.views = j.optLong("views", -1);
                items.add(x);
            }
            memory.put(k, items);
            return new ArrayList<Item>(items);
        } catch (Exception e) { return null; }
    }

    private static void store(Context ctx, String q, boolean shorts, List<Item> items) {
        String k = cacheKey(q, shorts);
        memory.put(k, new ArrayList<Item>(items));
        try {
            JSONArray a = new JSONArray();
            for (Item x : items) {
                a.put(new JSONObject().put("id", x.id).put("title", x.title).put("channel", x.channel).put("channelId", x.channelId)
                        .put("thumb", x.thumbUrl).put("published", x.published).put("duration", x.duration).put("views", x.views));
            }
            SharedPreferences p = ctx.getSharedPreferences("similar", Context.MODE_PRIVATE);
            SharedPreferences.Editor e = p.edit();
            if (p.getAll().size() > 60) e.clear();                                // keep the cache small
            e.putString(k, new JSONObject().put("t", System.currentTimeMillis()).put("items", a).toString()).apply();
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ text helpers

    static String html(String s) {
        return s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">");
    }

    static String age(String iso) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            long d = (System.currentTimeMillis() - f.parse(iso.substring(0, 19)).getTime()) / 86400000L;
            if (d < 1) return "today";
            if (d < 7) return d + (d == 1 ? " day ago" : " days ago");
            if (d < 31) return (d / 7) + (d / 7 == 1 ? " week ago" : " weeks ago");
            if (d < 365) return (d / 30) + (d / 30 == 1 ? " month ago" : " months ago");
            return (d / 365) + (d / 365 == 1 ? " year ago" : " years ago");
        } catch (Exception e) { return ""; }
    }
}
