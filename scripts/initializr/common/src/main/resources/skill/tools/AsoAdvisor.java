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

/// AsoAdvisor -- turns the build cloud's App Store Optimization insights into proposed edits to
/// the listing text in `cn1-metadata`, for the developer (or you) to review before
/// `mvn cn1:metadata-push`.
///
/// ```
/// mvn cn1:aso-report                                  # writes target/cn1-aso/insights.json
/// java tools/AsoAdvisor.java                          # finds that file and cn1-metadata
/// java tools/AsoAdvisor.java --insights i.json path/to/cn1-metadata
/// java tools/AsoAdvisor.java --write                  # also rewrites apple/<primary>/keywords.txt
/// ```
///
/// From an agent, the insights can come from the `codenameone-cloud` MCP server instead:
/// `call_api GET /api/v2/aso/apps/{appId}/insights`, saved to a file and passed with `--insights`.
///
/// What it proposes:
/// - Apple keyword field: the words of opportunity and falling terms that the name, subtitle and
///   keyword field do not already index, fitted into the 100 bytes; words the name or subtitle
///   already index are taken out of it first, since they spend bytes for nothing.
/// - Every store: opportunity and falling terms missing from the name and subtitle (Google Play
///   also searches the description). Those are prose, so they are listed, never written.
/// - Context: competitor listing changes and how ranks moved after the last listing push.
///
/// Only `--write` changes a file, and only the Apple keyword field; run `java tools/ListingCopy.java`
/// afterwards. Ranks come from public store search and are approximate.
///
/// Exit status: 0 when it ran, 2 for a bad command line or a missing input.
public class AsoAdvisor {

    static final int APPLE_KEYWORD_BYTES = 100;

    public static void main(String[] args) throws Exception {
        String insightsArg = null;
        String dirArg = null;
        boolean write = false;
        String countryArg = null;
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            switch (a) {
                case "--write" -> write = true;
                case "--insights" -> {
                    if (i + 1 >= args.length) {
                        usage();
                        System.exit(2);
                    }
                    insightsArg = args[++i];
                }
                case "--country" -> {
                    if (i + 1 >= args.length) {
                        usage();
                        System.exit(2);
                    }
                    countryArg = lower(args[++i]).strip();
                }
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
                    dirArg = a;
                }
            }
        }
        Path insightsFile = insightsArg != null ? Paths.get(insightsArg) : firstExisting(
                "target/cn1-aso/insights.json", "common/target/cn1-aso/insights.json",
                "build/cn1-aso/insights.json", "common/build/cn1-aso/insights.json");
        if (insightsFile == null || !Files.isRegularFile(insightsFile)) {
            System.err.println("error: no insights file; run mvn cn1:aso-report (or gradle cn1AsoReport) first, "
                    + "or pass --insights <file>");
            System.exit(2);
        }
        Path root = dirArg != null ? Paths.get(dirArg) : firstExisting("cn1-metadata", "common/cn1-metadata");
        if (root == null || !Files.isDirectory(root)) {
            System.err.println("error: no cn1-metadata folder (create one: mvn cn1:metadata-init)");
            System.exit(2);
        }
        Object parsed = new Json(Files.readString(insightsFile, StandardCharsets.UTF_8)).value();
        if (!(parsed instanceof Map<?, ?> insights)) {
            System.err.println("error: " + insightsFile + " is not an insights object");
            System.exit(2);
            return;
        }
        System.out.println("ASO advice for " + str(insights.get("app")) + " from " + insightsFile);
        for (String store : List.of("apple", "google")) {
            Path s = root.resolve(store);
            if (Files.isDirectory(s)) {
                advise(store, s, insights, write, countryArg);
            }
        }
        funnel(insights);
        context(insights);
    }

    /// The store funnel's biggest leak per store, mapped to what to change: impressions are the
    /// words (this tool's keyword advice), page view to download is the screenshots and the first
    /// lines, and everything after the download happens in the app, not on the listing.
    static void funnel(Map<?, ?> insights) {
        if (!(insights.get("funnel") instanceof Map<?, ?> f)) {
            return;
        }
        if (Boolean.TRUE.equals(f.get("locked"))) {
            System.out.println();
            System.out.println("Funnel: on the " + ("enterprise".equals(f.get("requires")) ? "Enterprise" : "Pro")
                    + " plan (https://www.codenameone.com/pricing/)");
            return;
        }
        if (!(f.get("stores") instanceof List<?> stores)) {
            return;
        }
        for (Object o : stores) {
            if (!(o instanceof Map<?, ?> st) || !(st.get("biggestLeak") instanceof Map<?, ?> leak)) {
                continue;
            }
            String stage = str(leak.get("stage"));
            String from = leak.get("from") == null ? null : str(leak.get("from"));
            Object yard = leak.get("target") != null ? leak.get("target") : leak.get("benchmark");
            System.out.println();
            System.out.println("Funnel (" + str(st.get("store")) + "): biggest leak is "
                    + (from == null ? stage : from + " -> " + stage)
                    + (leak.get("rate") instanceof Number r ? " (" + percent(r.doubleValue())
                    + (yard instanceof Number y ? " vs " + (leak.get("target") != null ? "target " : "benchmark ")
                    + percent(y.doubleValue()) : "") + ")" : ""));
            System.out.println("  " + leakAdvice(stage));
        }
    }

    /// What in cn1-metadata (or outside it) moves a leak at this stage.
    static String leakAdvice(String stage) {
        return switch (stage) {
            case "impression" -> "few people see the listing: the words decide that, so work the "
                    + "keyword advice above into keywords.txt (Apple), the name and the subtitle";
            case "page_view" -> "people see the listing in search and do not tap it: what shows in the results "
                    + "decides that -- the name, the subtitle, the icon and the first screenshots "
                    + "(store/storyboard.json, tools/StoreScreenshots.java)";
            case "download" -> "people open the page and leave: change the first screenshots and their captions "
                    + "(store/storyboard.json, tools/StoreScreenshots.java; references/store-launch.md), the "
                    + "subtitle and the first lines of description.txt, one at a time";
            default -> "not a listing problem: the drop is after the install (" + stage + "), so look at the "
                    + "app -- first-run speed and onboarding for first_open and day 1, the reason to come back for "
                    + "retention, the path to the goal for goals; the analytics events show where users stop";
        };
    }

    static String percent(double rate) {
        long tenths = Math.round(rate * 1000);
        return (tenths % 10 == 0 ? String.valueOf(tenths / 10) : (tenths / 10) + "." + (tenths % 10)) + "%";
    }

    static void usage() {
        System.err.println("usage: java AsoAdvisor.java [cn1-metadata dir] [--insights file] [--country code] [--write]");
    }

    static Path firstExisting(String... candidates) {
        for (String c : candidates) {
            if (Files.exists(Paths.get(c))) {
                return Paths.get(c);
            }
        }
        return null;
    }

    /// The terms worth working into the listing for one store: opportunities first, then terms
    /// that fell, in the order the cloud ranked them.
    /// The insight lists whose terms are worth indexing: near the first page, falling, or rising
    /// in demand.
    static final List<String> TARGET_KEYS = List.of("opportunities", "movedDown", "demandRising");

    static List<String> targetTerms(Map<?, ?> insights, String store, String country) {
        Set<String> out = new LinkedHashSet<>();
        for (String key : TARGET_KEYS) {
            if (insights.get(key) instanceof List<?> rows) {
                for (Object r : rows) {
                    if (r instanceof Map<?, ?> m && store.equals(str(m.get("store")))
                            && country.equals(lower(str(m.get("country"))))) {
                        String t = lower(str(m.get("term"))).strip();
                        if (!t.isEmpty()) {
                            out.add(t);
                        }
                    }
                }
            }
        }
        return new ArrayList<>(out);
    }

    static void advise(String store, Path dir, Map<?, ?> insights, boolean write, String countryArg)
            throws Exception {
        String locale = primaryLocale(dir);
        if (locale == null) {
            return;
        }
        String country = countryArg != null ? countryArg : countryOf(locale, insights, store);
        if (country == null) {
            System.out.println();
            System.out.println("== " + store + "/" + locale + ": the locale names no country and several are "
                    + "tracked (" + String.join(", ", countries(insights, store)) + "); pass --country <code>");
            return;
        }
        Path loc = dir.resolve(locale);
        String name = read(loc.resolve("name.txt"));
        String subtitle = read(loc.resolve("subtitle.txt"));
        String keywords = read(loc.resolve("keywords.txt"));
        String description = read(loc.resolve("description.txt"));
        List<String> terms = targetTerms(insights, store, country);
        System.out.println();
        System.out.println("== " + store + "/" + locale + " (primary), terms tracked in " + country);
        Set<String> others = countries(insights, store);
        others.remove(country);
        if (!others.isEmpty()) {
            System.out.println("  skipped terms tracked in " + String.join(", ", others)
                    + ": they belong to that country's locale (--country <code> to use them here)");
        }
        if (terms.isEmpty()) {
            System.out.println("  no opportunities, falling terms or rising demand for this store; nothing to change");
            return;
        }
        Set<String> titleWords = words(name + " " + subtitle);
        Set<String> searched = new LinkedHashSet<>(titleWords);
        if (store.equals("apple")) {
            searched.addAll(words(keywords.replace(',', ' ')));
        } else {
            searched.addAll(words(description));
        }
        for (String t : terms) {
            List<String> missing = new ArrayList<>();
            for (String w : words(t)) {
                if (!covers(searched, w)) {
                    missing.add(w);
                }
            }
            boolean inTitle = true;
            for (String w : words(t)) {
                inTitle &= covers(titleWords, w);
            }
            System.out.println("  \"" + t + "\": " + (missing.isEmpty()
                    ? (inTitle ? "already in the name or subtitle" : "indexed, but not in the name or subtitle, "
                            + "which weigh the most")
                    : "not indexed (" + String.join(", ", missing) + ")"));
        }
        if (store.equals("apple")) {
            if (bytes(keywords) > APPLE_KEYWORD_BYTES) {
                System.out.println("  warning: the keyword field is " + bytes(keywords) + " bytes, over Apple's "
                        + APPLE_KEYWORD_BYTES + "; shorten it before adding anything");
            }
            String proposed = proposeAppleKeywords(keywords, titleWords, terms);
            if (proposed.equals(proposeAppleKeywords(keywords, Set.of(), List.of()))) {
                System.out.println("  keyword field: no change");
            } else {
                System.out.println("  keyword field now:      " + keywords);
                System.out.println("  keyword field proposed: " + proposed + "  (" + bytes(proposed) + "/"
                        + APPLE_KEYWORD_BYTES + " bytes)");
                if (write) {
                    Files.writeString(loc.resolve("keywords.txt"), proposed + "\n", StandardCharsets.UTF_8);
                    System.out.println("  wrote " + loc.resolve("keywords.txt")
                            + "; check it with java tools/ListingCopy.java, then mvn cn1:metadata-push");
                }
            }
        } else {
            System.out.println("  Google Play has no keyword field: work the missing words into the short "
                    + "description (80) and the description's first lines, naturally, once each");
        }
    }

    /// The Apple keyword field with the target words added: existing entries kept unless the name or
    /// subtitle already index them, then each missing word of each target term, while it fits.
    /// Comma separated with no spaces, every byte counted as the store counts it.
    static String proposeAppleKeywords(String current, Set<String> titleWords, List<String> terms) {
        List<String> out = new ArrayList<>();
        Set<String> have = new LinkedHashSet<>();
        for (String k : current.split(",")) {
            // Existing words keep their case: Apple matches without it, and lower-casing can grow
            // a field ("I" with a dot above is two bytes, its lower case three) past the limit.
            List<String> kept = new ArrayList<>();
            for (String w : k.strip().split("\\s+")) {
                if (!w.isEmpty() && !covers(titleWords, lower(w))) {
                    kept.add(w);
                }
            }
            String t = String.join(" ", kept);
            if (t.isEmpty() || have.contains(lower(t))) {
                continue;
            }
            out.add(t);
            have.add(lower(t));
            have.addAll(words(t));
        }
        for (String term : terms) {
            for (String w : words(term)) {
                if (covers(titleWords, w) || covers(have, w)) {
                    continue;
                }
                List<String> trial = new ArrayList<>(out);
                trial.add(w);
                if (bytes(String.join(",", trial)) <= APPLE_KEYWORD_BYTES) {
                    out = trial;
                    have.add(w);
                }
            }
        }
        return String.join(",", out);
    }

    /// Whether `w` is in `set`, counting a plural and its singular as one word: Apple matches
    /// plurals itself, so `streaks` costs nothing extra when `streak` is indexed.
    static boolean covers(Set<String> set, String w) {
        if (set.contains(w)) {
            return true;
        }
        // One side is the other's plural; two reduced stems are never compared, so "news" and
        // "new" stay apart only through singular()'s exceptions, and "axes" never meets "ax".
        if (set.contains(singular(w)) || set.contains(iesPlain(w))) {
            return true;
        }
        for (String s : set) {
            if (singular(s).equals(w) || iesPlain(s).equals(w)) {
                return true;
            }
        }
        return false;
    }

    /// A rough English singular (trailing "es" after s, x, z, ch, sh; otherwise a trailing "s").
    /// Only words of four letters or more, so "bus" and "gas" stay as they are.
    static final Set<String> NOT_PLURAL = Set.of("series", "species", "plus", "this", "lens", "chaos", "canvas",
            "atlas", "pros", "ios", "macos");

    /// "movies" is "movie" plus "s", not "movy": for an "-ies" word, the plain "-s" strip is the
    /// other candidate singular() cannot pick between. Any other word is returned unchanged.
    static String iesPlain(String w) {
        return w.length() > 4 && w.endsWith("ies") && !NOT_PLURAL.contains(w) ? w.substring(0, w.length() - 1) : w;
    }

    static String singular(String w) {
        if (w.length() < 4 || !w.endsWith("s") || w.endsWith("ss") || w.endsWith("us") || w.endsWith("is")
                || w.endsWith("ws") || NOT_PLURAL.contains(w)) {
            return w;
        }
        if (w.endsWith("ies") && w.length() > 4) {
            return w.substring(0, w.length() - 3) + "y";
        }
        if (w.endsWith("ches") || w.endsWith("shes") || w.endsWith("xes") || w.endsWith("zes")
                || w.endsWith("sses")) {
            return w.substring(0, w.length() - 2);
        }
        return w.substring(0, w.length() - 1);
    }

    /// The store country a metadata locale is searched in: its region ("en-US" is us), the one
    /// country tracked when the locale names none, or null when that is ambiguous.
    static String countryOf(String locale, Map<?, ?> insights, String store) {
        int dash = locale.lastIndexOf('-');
        if (dash > 0 && locale.length() - dash == 3) {
            return lower(locale.substring(dash + 1));
        }
        Set<String> tracked = countries(insights, store);
        return tracked.size() == 1 ? tracked.iterator().next() : tracked.isEmpty() ? "us" : null;
    }

    static Set<String> countries(Map<?, ?> insights, String store) {
        Set<String> out = new java.util.TreeSet<>();
        for (String key : TARGET_KEYS) {
            if (insights.get(key) instanceof List<?> rows) {
                for (Object r : rows) {
                    if (r instanceof Map<?, ?> m && store.equals(str(m.get("store")))) {
                        String c = lower(str(m.get("country")));
                        if (!c.isEmpty()) {
                            out.add(c);
                        }
                    }
                }
            }
        }
        return out;
    }

    static void context(Map<?, ?> insights) {
        if (insights.get("competitorChanges") instanceof List<?> rows && !rows.isEmpty()) {
            System.out.println();
            System.out.println("Competitors changed their listings (their new words may be worth tracking):");
            for (Object r : rows) {
                if (r instanceof Map<?, ?> m) {
                    System.out.println("  " + str(m.get("listing")) + " " + str(m.get("field")) + ": \""
                            + str(m.get("from")) + "\" -> \"" + str(m.get("to")) + "\"");
                }
            }
        }
        if (insights.get("listingChange") instanceof Map<?, ?> c && c.get("changedDay") != null) {
            System.out.println();
            System.out.println("Since the last listing push: mean rank " + str(c.get("meanRankBefore")) + " -> "
                    + str(c.get("meanRankAfter")) + ". " + str(c.get("note")));
        }
    }

    static String primaryLocale(Path dir) throws Exception {
        Path p = dir.resolve("primary_locale.txt");
        if (Files.isRegularFile(p)) {
            String s = Files.readString(p).strip();
            if (!s.isEmpty() && Files.isDirectory(dir.resolve(s))) {
                return s;
            }
        }
        // As cn1:metadata-push decides (StoreMetadata): the first locale, in name order, that has
        // a field written; en-US only when none has.
        try (var s = Files.list(dir)) {
            return s.filter(Files::isDirectory).filter(AsoAdvisor::hasField).map(x -> x.getFileName().toString())
                    .sorted().findFirst().orElse(Files.isDirectory(dir.resolve("en-US")) ? "en-US" : null);
        }
    }

    static boolean hasField(Path localeDir) {
        try (var s = Files.list(localeDir)) {
            return s.anyMatch(f -> f.getFileName().toString().endsWith(".txt") && Files.isRegularFile(f));
        } catch (java.io.IOException e) {
            return false;
        }
    }

    static String read(Path p) throws Exception {
        return Files.isRegularFile(p) ? Files.readString(p, StandardCharsets.UTF_8).strip() : "";
    }

    /// Lower-cased words, split on anything that is not a letter or digit. One-letter Latin words
    /// are dropped; a single CJK character is a whole word and is kept.
    static Set<String> words(String s) {
        Set<String> out = new LinkedHashSet<>();
        for (String w : lower(s).split("[^\\p{L}\\p{M}\\p{N}]+")) {
            if (w.length() > 1 || (w.length() == 1 && w.charAt(0) > 127)) {
                out.add(w);
            }
        }
        return out;
    }

    static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }

    static int bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8).length;
    }

    static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    /// Just enough JSON for the insights file: objects, arrays, strings, numbers, booleans, null.
    static final class Json {
        private final String s;
        private int i;

        Json(String s) {
            this.s = s;
        }

        Object value() {
            ws();
            if (i >= s.length()) {
                throw new IllegalArgumentException("unexpected end of JSON");
            }
            char c = s.charAt(i);
            if (c == '{') {
                Map<String, Object> m = new LinkedHashMap<>();
                i++;
                ws();
                if (peek('}')) {
                    return m;
                }
                do {
                    ws();
                    String k = string();
                    ws();
                    expect(':');
                    m.put(k, value());
                    ws();
                } while (peek(','));
                expect('}');
                return m;
            }
            if (c == '[') {
                List<Object> l = new ArrayList<>();
                i++;
                ws();
                if (peek(']')) {
                    return l;
                }
                do {
                    l.add(value());
                    ws();
                } while (peek(','));
                expect(']');
                return l;
            }
            if (c == '"') {
                return string();
            }
            if (s.startsWith("true", i)) {
                i += 4;
                return Boolean.TRUE;
            }
            if (s.startsWith("false", i)) {
                i += 5;
                return Boolean.FALSE;
            }
            if (s.startsWith("null", i)) {
                i += 4;
                return null;
            }
            int start = i;
            while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) {
                i++;
            }
            if (start == i) {
                throw new IllegalArgumentException("bad JSON at " + i);
            }
            String n = s.substring(start, i);
            return n.contains(".") || n.contains("e") || n.contains("E") ? (Object) Double.valueOf(n)
                    : (Object) Long.valueOf(n);
        }

        private String string() {
            expect('"');
            StringBuilder b = new StringBuilder();
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '"') {
                    return b.toString();
                }
                if (c == '\\') {
                    char e = s.charAt(i++);
                    switch (e) {
                        case 'n' -> b.append('\n');
                        case 't' -> b.append('\t');
                        case 'r' -> b.append('\r');
                        case 'b' -> b.append('\b');
                        case 'f' -> b.append('\f');
                        case 'u' -> {
                            b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                            i += 4;
                        }
                        default -> b.append(e);
                    }
                } else {
                    b.append(c);
                }
            }
            throw new IllegalArgumentException("unterminated JSON string");
        }

        private void ws() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
                i++;
            }
        }

        private boolean peek(char c) {
            if (i < s.length() && s.charAt(i) == c) {
                i++;
                return true;
            }
            return false;
        }

        private void expect(char c) {
            if (!peek(c)) {
                throw new IllegalArgumentException("expected '" + c + "' at " + i);
            }
        }
    }
}
