/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */

import java.awt.image.BufferedImage;
import java.io.File;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import javax.imageio.ImageIO;

/// ListingCopy -- checks the store listing in a `cn1-metadata` folder before
/// `mvn cn1:metadata-push` sends it, and prints what each field uses of its limit.
///
/// ```
/// java tools/ListingCopy.java                       # ./cn1-metadata or common/cn1-metadata
/// java tools/ListingCopy.java path/to/cn1-metadata
/// java tools/ListingCopy.java --report              # the character budget table only
/// ```
///
/// Findings:
/// - ERROR -- the store rejects it or the push fails: a field over its limit, a
///   malformed URL, an Apple keyword field with a word over the byte budget,
///   a screenshot of the wrong size or with an alpha channel, too many images.
/// - WARN -- legal but costs installs or invites review trouble: Apple keywords
///   repeating words already in the name or subtitle (Apple indexes those
///   already, so they waste the 100 bytes), spaces after keyword commas,
///   ranking/price words in a title ("best", "#1", "free" -- Google Play's
///   metadata policy forbids them), ALL-CAPS or emoji in a title, a word
///   repeated so often in a description it reads as keyword stuffing, a
///   required field left empty, a locale missing a field the primary has.
/// - NOTE -- an empty budget worth using (subtitle, promotional text).
///
/// Exit status: 0 with no ERROR, 1 with at least one, 2 for a bad command line.
public class ListingCopy {

    /// A field's file, its limit and how the limit is counted.
    record Field(String file, int limit, boolean bytes, boolean required, String label) {
    }

    static final List<Field> APPLE = List.of(
            new Field("name", 30, false, true, "App name"),
            new Field("subtitle", 30, false, false, "Subtitle"),
            new Field("keywords", 100, true, true, "Keywords"),
            new Field("promotional_text", 170, false, false, "Promotional text"),
            new Field("description", 4000, false, true, "Description"),
            new Field("whats_new", 4000, false, false, "What's new"),
            new Field("marketing_url", 255, false, false, "Marketing URL"),
            new Field("support_url", 255, false, true, "Support URL"),
            new Field("privacy_url", 255, false, true, "Privacy policy URL"));

    static final List<Field> GOOGLE = List.of(
            new Field("name", 30, false, true, "Title"),
            new Field("subtitle", 80, false, true, "Short description"),
            new Field("description", 4000, false, true, "Full description"),
            new Field("whats_new", 500, false, false, "Release notes"),
            new Field("support_url", 255, false, false, "Website"));

    /// Screenshot folders this tool knows the size rules of.
    static final Map<String, int[]> EXACT = Map.of(
            "APP_IPHONE_67", new int[] {1290, 2796, 1320, 2868},
            "APP_IPHONE_65", new int[] {1242, 2688, 1284, 2778},
            "APP_IPAD_PRO_3GEN_129", new int[] {2048, 2732, 2064, 2752},
            "APP_IPAD_PRO_129", new int[] {2048, 2732, 2064, 2752},
            "featureGraphic", new int[] {1024, 500});

    /// Words Google Play's metadata policy keeps out of titles, and Apple review dislikes too.
    static final List<String> TITLE_BANNED = List.of("best", "#1", "top", "free", "sale", "discount", "new",
            "no.1", "number one", "cheap", "cheapest", "download now", "install now");

    static int errors;
    static int warnings;

    public static void main(String[] args) throws Exception {
        String dir = null;
        boolean reportOnly = false;
        for (String a : args) {
            switch (a) {
                case "--report" -> reportOnly = true;
                case "-h", "--help" -> {
                    usage();
                    return;
                }
                default -> {
                    if (a.startsWith("--")) {
                        System.err.println("error: unknown option " + a);
                        usage();
                        System.exit(2);
                    }
                    dir = a;
                }
            }
        }
        Path root = dir != null ? Paths.get(dir) : find();
        if (root == null || !Files.isDirectory(root)) {
            System.err.println("error: no cn1-metadata folder" + (dir != null ? " at " + dir : " here or in common/")
                    + " (create one: mvn cn1:metadata-init)");
            System.exit(2);
        }
        System.out.println("Checking " + root);
        for (String store : List.of("apple", "google")) {
            Path s = root.resolve(store);
            if (Files.isDirectory(s)) {
                checkStore(store, s, reportOnly);
            }
        }
        System.out.println();
        System.out.println(errors + " error(s), " + warnings + " warning(s)");
        System.exit(errors > 0 ? 1 : 0);
    }

    static void usage() {
        System.err.println("usage: java ListingCopy.java [cn1-metadata dir] [--report]");
    }

    static Path find() {
        for (String c : List.of("cn1-metadata", "common/cn1-metadata")) {
            if (Files.isDirectory(Paths.get(c))) {
                return Paths.get(c);
            }
        }
        return null;
    }

    static void checkStore(String store, Path dir, boolean reportOnly) throws Exception {
        List<Field> fields = store.equals("apple") ? APPLE : GOOGLE;
        Map<String, Map<String, String>> byLocale = new TreeMap<>();
        File[] locales = dir.toFile().listFiles(File::isDirectory);
        if (locales == null) {
            return;
        }
        for (File l : locales) {
            Map<String, String> values = new LinkedHashMap<>();
            for (Field f : fields) {
                Path p = l.toPath().resolve(f.file() + ".txt");
                values.put(f.file(), Files.isRegularFile(p) ? Files.readString(p, StandardCharsets.UTF_8).strip() : "");
            }
            byLocale.put(l.getName(), values);
        }
        String primary = primaryLocale(store, dir, byLocale.keySet());
        for (Map.Entry<String, Map<String, String>> e : byLocale.entrySet()) {
            String locale = e.getKey();
            Map<String, String> v = e.getValue();
            String where = store + "/" + locale;
            System.out.println();
            System.out.println("== " + where + (locale.equals(primary) ? " (primary)" : ""));
            for (Field f : fields) {
                String text = v.get(f.file());
                int used = f.bytes() ? text.getBytes(StandardCharsets.UTF_8).length : text.codePointCount(0, text.length());
                String bar = f.limit() >= 1000 ? "" : " " + bar(used, f.limit());
                System.out.printf("  %-19s %4d/%-4d%s%s%n", f.label(), used, f.limit(), f.bytes() ? " bytes" : "", bar);
                if (reportOnly) {
                    continue;
                }
                if (used > f.limit()) {
                    error(where, f.label() + " is " + used + (f.bytes() ? " bytes" : " characters")
                            + ", over the limit of " + f.limit());
                }
                if (text.isEmpty() && f.required() && !byLocale.get(primary).get(f.file()).isEmpty()
                        && !locale.equals(primary)) {
                    warn(where, f.label() + " is empty; the store falls back to the primary locale's text");
                } else if (text.isEmpty() && f.required() && locale.equals(primary)) {
                    warn(where, f.label() + " is empty; the store needs it before the first review");
                }
                if (f.file().endsWith("_url") && !text.isEmpty()) {
                    checkUrl(where, f.label(), text);
                }
            }
            if (reportOnly) {
                continue;
            }
            title(where, v.get("name"), store);
            if (store.equals("apple")) {
                keywords(where, v.get("keywords"), v.get("name"), v.get("subtitle"));
                if (v.get("subtitle").isEmpty()) {
                    note(where, "no subtitle: 30 indexed characters left unused");
                }
                if (v.get("promotional_text").isEmpty()) {
                    note(where, "no promotional text: the one field you can change without a new version");
                }
            } else {
                if (!v.get("subtitle").isEmpty() && v.get("subtitle").equalsIgnoreCase(v.get("name"))) {
                    warn(where, "the short description repeats the title");
                }
            }
            description(where, v.get("description"));
            images(where, dir.resolve(locale), store);
        }
    }

    static String primaryLocale(String store, Path dir, Set<String> locales) throws Exception {
        Path p = dir.resolve("primary_locale.txt");
        if (Files.isRegularFile(p)) {
            String s = Files.readString(p, StandardCharsets.UTF_8).strip();
            if (!s.isEmpty() && locales.contains(s)) {
                return s;
            }
        }
        return locales.contains("en-US") ? "en-US" : locales.isEmpty() ? "" : locales.iterator().next();
    }

    static void title(String where, String name, String store) {
        if (name.isEmpty()) {
            return;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        for (String b : TITLE_BANNED) {
            if (containsWord(lower, b)) {
                warn(where, "the title says \"" + b + "\"; ranking, price and promotion words in a title are against"
                        + " Google Play's metadata policy and a common App Store rejection");
            }
        }
        // \p{Lu}, not \p{L}: Hebrew, Arabic and CJK have no case, so they equal their own
        // upper case without shouting.
        for (String word : name.split("\\s+")) {
            if (word.length() > 3 && word.equals(word.toUpperCase(Locale.ROOT)) && word.matches(".*\\p{Lu}.*")
                    && !word.matches("[A-Z0-9]{2,5}")) {
                warn(where, "\"" + word + "\" in the title is in capitals; stores treat shouting as spam");
            }
        }
        if (name.codePoints().anyMatch(ListingCopy::isEmoji)) {
            warn(where, "the title contains an emoji; Google Play forbids emoji in titles");
        }
        if (store.equals("apple") && name.contains(" - ") && name.length() > 25) {
            note(where, "\"Name - tagline\" titles truncate under the icon; the subtitle is the place for the tagline");
        }
    }

    static void keywords(String where, String keywords, String name, String subtitle) {
        if (keywords.isEmpty()) {
            return;
        }
        if (keywords.contains(", ")) {
            warn(where, "spaces after commas in keywords spend bytes for nothing; write a,b,c");
        }
        Set<String> indexed = new TreeSet<>();
        for (String w : (name + " " + subtitle).toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (w.length() > 1) {
                indexed.add(w);
            }
        }
        Set<String> seen = new LinkedHashSet<>();
        List<String> dup = new ArrayList<>();
        List<String> wasted = new ArrayList<>();
        for (String k : keywords.split(",")) {
            String t = k.strip().toLowerCase(Locale.ROOT);
            if (t.isEmpty()) {
                warn(where, "an empty keyword between two commas");
                continue;
            }
            if (!seen.add(t)) {
                dup.add(t);
            }
            for (String w : t.split("\\s+")) {
                if (indexed.contains(w)) {
                    wasted.add(w);
                }
            }
            if (t.endsWith("s") && seen.contains(t.substring(0, t.length() - 1))) {
                note(where, "\"" + t + "\" and its singular are both keywords; Apple matches plurals itself");
            }
        }
        if (!dup.isEmpty()) {
            warn(where, "keywords listed twice: " + String.join(", ", dup));
        }
        if (!wasted.isEmpty()) {
            warn(where, "keywords already in the name or subtitle (Apple indexes those already): "
                    + String.join(", ", new LinkedHashSet<>(wasted)));
        }
    }

    static void description(String where, String text) {
        if (text.isEmpty()) {
            return;
        }
        String[] words = text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+");
        int total = 0;
        Map<String, Integer> counts = new TreeMap<>();
        for (String w : words) {
            if (w.length() < 4) {
                continue;
            }
            total++;
            counts.merge(w, 1, Integer::sum);
        }
        if (total < 60) {
            return;
        }
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            if (e.getValue() >= 6 && e.getValue() * 100 / total >= 4) {
                warn(where, "\"" + e.getKey() + "\" is " + e.getValue() + " of " + total
                        + " words in the description; Google Play reads that as keyword stuffing");
            }
        }
        String first = text.lines().findFirst().orElse("");
        if (first.length() > 170) {
            note(where, "the description's first line is " + first.length()
                    + " characters; only about the first 170 show before \"more\"");
        }
    }

    static void images(String where, Path locale, String store) throws Exception {
        // metadata-push uploads images/<type>/ as well as screenshots/<type>/.
        Map<String, Integer> counts = new java.util.TreeMap<>();
        imagesUnder(where, locale.resolve("images"), store, counts);
        imagesUnder(where, locale.resolve("screenshots"), store, counts);
        // The two folders upload as one set per type, so the limits apply to the total.
        for (Map.Entry<String, Integer> c : counts.entrySet()) {
            int n = c.getValue();
            int max = c.getKey().equals("featureGraphic") ? 1 : store.equals("google") ? 8 : 10;
            if (n > max) {
                error(where, c.getKey() + " has " + n + " images; the store takes " + max);
            }
            if (store.equals("google") && c.getKey().equals("phoneScreenshots") && n < 2) {
                error(where, "phoneScreenshots needs at least 2 images");
            }
        }
    }

    static void imagesUnder(String where, Path shots, String store, Map<String, Integer> counts) throws Exception {
        if (!Files.isDirectory(shots)) {
            return;
        }
        File[] types = shots.toFile().listFiles(File::isDirectory);
        if (types == null) {
            return;
        }
        for (File type : types) {
            File[] files = type.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).matches(".*\\.(png|jpe?g)"));
            if (files == null || files.length == 0) {
                continue;
            }
            counts.merge(type.getName(), files.length, Integer::sum);
            for (File f : files) {
                BufferedImage img = ImageIO.read(f);
                String name = type.getName() + "/" + f.getName();
                if (img == null) {
                    error(where, name + " is not a readable PNG or JPEG");
                    continue;
                }
                if (f.length() > 10L * 1024 * 1024) {
                    error(where, name + " is over 10 MB");
                }
                if (img.getColorModel().hasAlpha()) {
                    error(where, name + " has an alpha channel; both stores refuse it");
                }
                int w = img.getWidth(), h = img.getHeight();
                int[] exact = EXACT.get(type.getName());
                if (exact != null) {
                    boolean ok = false;
                    for (int i = 0; i + 1 < exact.length; i += 2) {
                        // Screenshots may be portrait or landscape; the feature graphic is landscape only.
                        ok |= exact[i] == w && exact[i + 1] == h
                                || !type.getName().equals("featureGraphic") && exact[i] == h && exact[i + 1] == w;
                    }
                    if (!ok) {
                        error(where, name + " is " + w + "x" + h + "; " + type.getName() + " takes "
                                + exact[0] + "x" + exact[1] + (exact.length > 2 ? " or " + exact[2] + "x" + exact[3] : ""));
                    }
                } else if (store.equals("google")) {
                    int lo = Math.min(w, h), hi = Math.max(w, h);
                    if (lo < 320 || hi > 3840 || hi > 2 * lo) {
                        error(where, name + " is " + w + "x" + h + "; Play takes 320 to 3840 px with sides at most 2:1");
                    }
                }
            }
        }
    }

    static void checkUrl(String where, String label, String url) {
        try {
            URI u = new URI(url);
            if (!"https".equals(u.getScheme()) && !"http".equals(u.getScheme()) || u.getHost() == null) {
                error(where, label + " is not an http(s) URL: " + url);
            } else if ("http".equals(u.getScheme())) {
                warn(where, label + " uses http; reviewers open it, use https");
            }
            if (u.getHost() != null && (u.getHost().equals("localhost") || u.getHost().endsWith(".example")
                    || u.getHost().equals("example.com"))) {
                error(where, label + " points at a placeholder host: " + url);
            }
        } catch (Exception e) {
            error(where, label + " is not a valid URL: " + url);
        }
    }

    static boolean containsWord(String text, String word) {
        int i = text.indexOf(word);
        while (i >= 0) {
            boolean start = i == 0 || !Character.isLetterOrDigit(text.charAt(i - 1));
            int end = i + word.length();
            boolean stop = end >= text.length() || !Character.isLetterOrDigit(text.charAt(end));
            if (start && stop) {
                return true;
            }
            i = text.indexOf(word, i + 1);
        }
        return false;
    }

    static boolean isEmoji(int cp) {
        return cp >= 0x1F300 && cp <= 0x1FAFF || cp >= 0x2600 && cp <= 0x27BF || cp >= 0x1F000 && cp <= 0x1F2FF;
    }

    static String bar(int used, int limit) {
        int n = Math.min(20, (int) Math.round(20.0 * used / limit));
        return "[" + "#".repeat(n) + ".".repeat(Math.max(0, 20 - n)) + "]" + (used > limit ? " OVER" : "");
    }

    static void error(String where, String m) {
        errors++;
        System.out.println("  ERROR " + m);
    }

    static void warn(String where, String m) {
        warnings++;
        System.out.println("  WARN  " + m);
    }

    static void note(String where, String m) {
        System.out.println("  NOTE  " + m);
    }
}
