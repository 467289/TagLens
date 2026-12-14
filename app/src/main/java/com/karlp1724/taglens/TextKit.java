package com.karlp1724.taglens;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rule-based text analysis (no AI): keywords, extractive summary, and title/description/tag/hashtag suggestions.
 * Pure Java so it can be unit-tested off the phone.
 */
public final class TextKit {
    private TextKit() { }

    public static final int YOUTUBE = 0, SHORTS = 1, TIKTOK = 2, REELS = 3;
    public static final String[] PLATFORM_NAMES = {"YouTube", "YouTube Shorts", "TikTok", "Facebook / Instagram Reels"};

    /** Everything the app shows for one video. */
    public static class Result {
        public String summary = "";
        public List<String> keywords = new ArrayList<String>();
        public List<String> titles = new ArrayList<String>();
        public String description = "";
        public List<String> tags = new ArrayList<String>();
        public List<String> hashtags = new ArrayList<String>();
        public List<String> originalHashtags = new ArrayList<String>();
    }

    private static final Set<String> STOP = new HashSet<String>(Arrays.asList((
            "a about above after again against all also am an and any are aren't as at be because been before being below "
            + "between both but by can can't cannot could couldn't did didn't do does doesn't doing don't down during each "
            + "few for from further get got had hadn't has hasn't have haven't having he he'd he'll he's her here here's "
            + "hers herself him himself his how how's i i'd i'll i'm i've if in into is isn't it it's its itself just "
            + "let's like make me more most much must mustn't my myself new no nor not now of off on once one only or other "
            + "ought our ours ourselves out over own really same see she she'd she'll she's should shouldn't so some such "
            + "than that that's the their theirs them themselves then there there's these they they'd they'll they're "
            + "they've this those through to too under until up us use used using very via video videos was wasn't watch "
            + "way we we'd we'll we're we've were weren't what what's when when's where where's which while who who's whom "
            + "why why's will with won't would wouldn't you you'd you'll you're you've your yours yourself yourselves "
            + "subscribe channel like comment comments share follow link links click bell notification please thanks thank "
            + "today day days time times part episode full official us video's vs amp http https www com get go going gonna "
            + "want know need also even still every lot lots back first last next best top step steps check example intro easy simple quick guide tutorial tutorials tips tip explained ultimate complete beginner beginners shorts short reel reels fyp foryou foryoupage viral trending tiktok youtube saved perfect ready minute minutes second seconds great good amazing awesome nice fresh things thing stuff").split(" ")));

    private static final Pattern URL = Pattern.compile("(https?://\\S+|www\\.\\S+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern HASHTAG = Pattern.compile("#([\\p{L}\\p{N}_]+)");
    private static final Pattern TIMESTAMP = Pattern.compile("^\\s*\\(?\\d{1,2}:\\d{2}(:\\d{2})?\\)?");
    private static final Pattern MENTION = Pattern.compile("@[\\w.]+");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N}'+-]*");

    // ------------------------------------------------------------------ basics

    public static List<String> hashtagsIn(String text) {
        ArrayList<String> out = new ArrayList<String>();
        if (text == null) return out;
        Matcher m = HASHTAG.matcher(text);
        while (m.find()) {
            String h = "#" + m.group(1);
            boolean dup = false;
            for (String o : out) if (o.equalsIgnoreCase(h)) dup = true;
            if (!dup) out.add(h);
        }
        return out;
    }

    /** Text without links, hashtags, @mentions and emoji. */
    public static String clean(String text) {
        if (text == null) return "";
        String t = URL.matcher(text).replaceAll(" ");
        t = HASHTAG.matcher(t).replaceAll(" ");
        t = MENTION.matcher(t).replaceAll(" ");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < t.length(); ) {
            int cp = t.codePointAt(i);
            int type = Character.getType(cp);
            boolean emoji = cp >= 0x1F000 || (cp >= 0x2600 && cp <= 0x27BF) || type == Character.OTHER_SYMBOL || type == Character.SURROGATE;
            b.appendCodePoint(emoji ? ' ' : cp);
            i += Character.charCount(cp);
        }
        return b.toString().replaceAll("[ \\t]+", " ").trim();
    }

    private static List<String> words(String text) {
        ArrayList<String> out = new ArrayList<String>();
        Matcher m = WORD.matcher(text.toLowerCase(Locale.ROOT));
        while (m.find()) out.add(m.group().replaceAll("^'+|'+$", ""));
        return out;
    }

    private static boolean contentWord(String w) {
        if (w.length() < 3 || STOP.contains(w)) return false;
        for (int i = 0; i < w.length(); i++) if (Character.isLetter(w.charAt(i))) return true;
        return false;
    }

    // ------------------------------------------------------------------ keywords

    /** Ranked keyword phrases (1–2 words). Title words count 3×, existing tags 4×, description 1×. */
    public static List<String> keywords(String title, String description, List<String> tags, int max) {
        final Map<String, Double> score = new HashMap<String, Double>();
        addScores(score, clean(title), 3.0);
        addScores(score, clean(description), 1.0);
        if (tags != null) for (String t : tags) addScores(score, clean(t), 4.0);
        // hashtags in the text are strong signals too
        for (String h : hashtagsIn((title == null ? "" : title) + " " + (description == null ? "" : description))) {
            String w = splitCamel(h.substring(1)).toLowerCase(Locale.ROOT);
            if (contentWord(w.replace(" ", ""))) score.put(w, getOr(score, w) + 3.0);
        }
        ArrayList<String> keys = new ArrayList<String>(score.keySet());
        Collections.sort(keys, new Comparator<String>() {
            @Override public int compare(String a, String b) {
                int c = Double.compare(score.get(b), score.get(a));
                return c != 0 ? c : a.compareTo(b);
            }
        });
        // drop single words already covered by a higher-ranked phrase, and near-duplicates
        ArrayList<String> out = new ArrayList<String>();
        for (String k : keys) {
            if (out.size() >= max) break;
            boolean covered = false;
            for (String o : out) {
                if (o.equals(k) || (o.contains(" ") && (" " + o + " ").contains(" " + k + " ")) || singular(o).equals(singular(k))) covered = true;
            }
            if (!covered) for (String o : out) if (o.replace(" ", "").equals(k.replace(" ", ""))) covered = true;
            double min = k.contains(" ") ? 2.5 : 1.0;
            if (!covered && score.get(k) >= min) out.add(k);
        }
        return out;
    }

    private static void addScores(Map<String, Double> score, String text, double weight) {
        for (String line : text.split("[\\n.!?;:,|()\\[\\]{}\"“”]+")) {
            List<String> w = words(line);
            for (int i = 0; i < w.size(); i++) {
                String a = w.get(i);
                if (!contentWord(a)) continue;
                score.put(a, getOr(score, a) + weight);
                if (i + 1 < w.size() && contentWord(w.get(i + 1))) {
                    String bg = a + " " + w.get(i + 1);
                    score.put(bg, getOr(score, bg) + weight * 1.6);
                }
            }
        }
    }

    private static double getOr(Map<String, Double> m, String k) { Double v = m.get(k); return v == null ? 0 : v; }

    private static String singular(String w) {
        if (w.endsWith("ies") && w.length() > 4) return w.substring(0, w.length() - 3) + "y";
        if (w.endsWith("s") && !w.endsWith("ss") && w.length() > 3) return w.substring(0, w.length() - 1);
        return w;
    }

    static String splitCamel(String s) {
        return s.replaceAll("([a-z])([A-Z])", "$1 $2").replace('_', ' ');
    }

    // ------------------------------------------------------------------ summary

    /** Extractive summary: the most keyword-rich real sentences, kept in their original order. */
    public static String summarize(String title, String description, List<String> keywords, int maxSentences) {
        String desc = description == null ? "" : description;
        ArrayList<String> sentences = new ArrayList<String>();
        for (String line : desc.split("\\n")) {
            String l = line.trim();
            if (l.length() == 0 || TIMESTAMP.matcher(l).find()) continue;
            String low = l.toLowerCase(Locale.ROOT);
            if (low.matches(".*(subscribe|follow me|follow us|patreon|sponsor|discount code|affiliate|business inquir|contact:|instagram:|facebook:|twitter:|tiktok:|music:|song:|©|all rights).*")) continue;
            String c = clean(l);
            if (c.length() < 25) continue;
            for (String s : c.split("(?<=[.!?])\\s+")) if (s.trim().length() >= 25) sentences.add(s.trim());
        }
        if (sentences.isEmpty()) {
            String c = clean(desc);
            if (c.length() >= 12) return capitalise(c.endsWith(".") ? c : c + ".");
            String t = clean(title);
            return t.length() == 0 ? "" : "This video is about " + lowerFirst(stripEndPunct(t)) + ".";
        }
        final double[] sc = new double[sentences.size()];
        for (int i = 0; i < sentences.size(); i++) {
            String s = sentences.get(i).toLowerCase(Locale.ROOT);
            double v = 0;
            for (int k = 0; k < keywords.size(); k++) if (s.contains(keywords.get(k))) v += (keywords.size() - k);
            int len = words(s).size();
            v = v / Math.sqrt(Math.max(6, len));
            if (i == 0) v *= 1.3;          // first sentence usually sets the topic
            sc[i] = v;
        }
        Integer[] idx = new Integer[sentences.size()];
        for (int i = 0; i < idx.length; i++) idx[i] = i;
        Arrays.sort(idx, new Comparator<Integer>() {
            @Override public int compare(Integer a, Integer b) { return Double.compare(sc[b], sc[a]); }
        });
        ArrayList<Integer> pick = new ArrayList<Integer>();
        for (int i = 0; i < idx.length && pick.size() < maxSentences; i++) pick.add(idx[i]);
        Collections.sort(pick);
        StringBuilder b = new StringBuilder();
        for (int i : pick) {
            String s = sentences.get(i);
            if (!s.matches(".*[.!?]$")) s += ".";
            if (b.length() > 0) b.append(' ');
            b.append(s);
        }
        String out = b.toString();
        return out.length() > 600 ? out.substring(0, 597).replaceAll("\\s+\\S*$", "") + "…" : out;
    }

    // ------------------------------------------------------------------ generators

    /** Builds all suggestions for a video. topicHint is the user's own description (My video tab) or the analysed text. */
    public static Result generate(String title, String description, List<String> existingTags, int platform) {
        return generate(title, description, existingTags, null, platform);
    }

    /** topic: the user's own "main topic" words, weighted like tags and kept first. */
    public static Result generate(String title, String description, List<String> existingTags, String topic, int platform) {
        Result r = new Result();
        if (topic != null && topic.trim().length() > 0) {
            ArrayList<String> t2 = new ArrayList<String>();
            String tp = topic.trim().toLowerCase(Locale.ROOT);
            t2.add(tp); t2.add(tp);                      // double weight
            if (existingTags != null) t2.addAll(existingTags);
            existingTags = t2;
        }
        r.originalHashtags = hashtagsIn((title == null ? "" : title) + "\n" + (description == null ? "" : description));
        r.keywords = keywords(title, description, existingTags, 12);
        if (topic != null && topic.trim().length() > 0) {
            String tp = topic.trim().toLowerCase(Locale.ROOT);
            r.keywords.remove(tp);
            r.keywords.add(0, tp);
        }
        r.summary = summarize(title, description, r.keywords, 3);
        String main = r.keywords.isEmpty() ? stripEndPunct(clean(title)) : r.keywords.get(0);
        String second = r.keywords.size() > 1 ? r.keywords.get(1) : "";
        r.titles = titles(main, second, title, platform);
        r.tags = tags(r.keywords, existingTags, platform);
        r.hashtags = hashtags(r.keywords, r.originalHashtags, platform);
        r.description = description(r.summary, r.keywords, r.hashtags, platform);
        return r;
    }

    static List<String> titles(String main, String second, String original, int platform) {
        String K = titleCase(main);
        String K2 = titleCase(second);
        LinkedHashSet<String> t = new LinkedHashSet<String>();
        if (K.length() == 0) return new ArrayList<String>(t);
        boolean two = K2.length() > 0 && !K2.toLowerCase(Locale.ROOT).contains(K.toLowerCase(Locale.ROOT))
                && !K.toLowerCase(Locale.ROOT).contains(K2.toLowerCase(Locale.ROOT));
        if (platform == YOUTUBE) {
            t.add(K + ": Everything You Need to Know");
            t.add(K + " Explained Simply");
            t.add(K + " for Beginners: A Complete Guide");
            if (two) t.add(K + " and " + K2 + " Made Easy");
            t.add("5 " + K + " Mistakes to Avoid");
            t.add("Learn " + K + " Step by Step");
        } else {
            t.add(K + " in 60 Seconds ⏱️");
            t.add("The " + K + " Trick Nobody Tells You");
            t.add("POV: You Finally Get " + K);
            if (two) t.add(K + " × " + K2 + " 🔥");
            t.add("Wait for the End… " + K);
            t.add("Try This " + K + " Idea Today");
        }
        ArrayList<String> out = new ArrayList<String>();
        int limit = platform == YOUTUBE ? 70 : 90;
        for (String s : t) if (s.length() <= limit && out.size() < 5) out.add(s);
        return out;
    }

    static List<String> tags(List<String> keywords, List<String> existing, int platform) {
        LinkedHashSet<String> t = new LinkedHashSet<String>();
        if (existing != null) for (String e : existing) { String c = e.trim().toLowerCase(Locale.ROOT); if (c.length() > 1) t.add(c); }
        for (String k : keywords) t.add(k);
        if (keywords.size() > 0) {
            String k = keywords.get(0);
            t.add(k + " tutorial");
            t.add(k + " tips");
            t.add(k + " for beginners");
            if (platform == SHORTS) t.add(k + " shorts");
        }
        ArrayList<String> out = new ArrayList<String>();
        int total = 0;
        for (String s : t) {                       // YouTube allows ~500 characters of tags
            if (total + s.length() + 1 > 480 || out.size() >= 20) break;
            out.add(s);
            total += s.length() + 1;
        }
        return out;
    }

    static List<String> hashtags(List<String> keywords, List<String> original, int platform) {
        ArrayList<String> out = new ArrayList<String>();
        HashSet<String> seen = new HashSet<String>();
        int fromKeys = 0;
        for (String k : keywords) {
            String tag = "#" + camel(k);
            if (tag.length() > 2 && tag.length() <= 30 && seen.add(tag.toLowerCase(Locale.ROOT))) { out.add(tag); fromKeys++; }
            if (fromKeys >= 3) break;
        }
        for (String o : original) {
            if (out.size() >= 6) break;
            if (seen.add(o.toLowerCase(Locale.ROOT))) out.add(o);
        }
        String[] extra = platform == SHORTS ? new String[]{"#shorts"} : platform == TIKTOK ? new String[]{"#fyp", "#foryou"}
                : platform == REELS ? new String[]{"#reels"} : new String[0];
        for (String e : extra) if (seen.add(e.toLowerCase(Locale.ROOT))) out.add(e);
        int max = platform == YOUTUBE ? 3 : 7;     // YouTube shows the first 3 above the title
        return new ArrayList<String>(out.subList(0, Math.min(max, out.size())));
    }

    static String description(String summary, List<String> keywords, List<String> hashtags, int platform) {
        StringBuilder b = new StringBuilder();
        String hook = summary.length() > 0 ? summary : (keywords.isEmpty() ? "" : "Everything about " + keywords.get(0) + ".");
        if (platform == YOUTUBE) {
            b.append(hook).append("\n\n");
            if (keywords.size() > 1) {
                b.append("In this video:\n");
                for (int i = 0; i < Math.min(5, keywords.size()); i++) b.append("• ").append(capitalise(keywords.get(i))).append("\n");
                b.append("\n");
            }
            b.append("If this helped you, like the video, subscribe for more and share it with a friend.\n\n");
            b.append(join(hashtags, " "));
        } else {
            String shortHook = hook.length() > 150 ? hook.substring(0, 147).replaceAll("\\s+\\S*$", "") + "…" : hook;
            b.append(shortHook).append("\n\n");
            b.append(platform == TIKTOK ? "Follow for more 👆" : "Save this for later 📌");
            b.append("\n\n").append(join(hashtags, " "));
        }
        return b.toString().trim();
    }

    // ------------------------------------------------------------------ helpers

    public static String join(List<String> items, String sep) {
        StringBuilder b = new StringBuilder();
        for (String s : items) { if (b.length() > 0) b.append(sep); b.append(s); }
        return b.toString();
    }

    static String camel(String phrase) {
        StringBuilder b = new StringBuilder();
        for (String w : phrase.split("[\\s-]+")) {
            String c = w.replaceAll("[^\\p{L}\\p{N}]", "");
            if (c.length() == 0) continue;
            b.append(Character.toUpperCase(c.charAt(0))).append(c.substring(1));
        }
        return b.toString();
    }

    static String titleCase(String s) {
        if (s == null) return "";
        Set<String> small = new HashSet<String>(Arrays.asList("a", "an", "and", "or", "the", "of", "in", "on", "for", "to", "vs"));
        StringBuilder b = new StringBuilder();
        String[] p = s.trim().split("\\s+");
        for (int i = 0; i < p.length; i++) {
            String w = p[i];
            if (w.length() == 0) continue;
            if (b.length() > 0) b.append(' ');
            if (i > 0 && small.contains(w.toLowerCase(Locale.ROOT))) b.append(w.toLowerCase(Locale.ROOT));
            else if (w.equals(w.toUpperCase(Locale.ROOT)) && w.length() <= 5) b.append(w);       // keep acronyms
            else b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return b.toString();
    }

    static String capitalise(String s) { return s.length() == 0 ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }
    static String lowerFirst(String s) {
        if (s.length() < 2) return s;
        return Character.isUpperCase(s.charAt(1)) ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }
    static String stripEndPunct(String s) { return s.replaceAll("[\\s.!?…:;,-]+$", ""); }
}
