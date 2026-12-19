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
                advise(store, s, insights, write);
            }
        }
        context(insights);
    }

    static void usage() {
        System.err.println("usage: java AsoAdvisor.java [cn1-metadata dir] [--insights file] [--write]");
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
    static List<String> targetTerms(Map<?, ?> insights, String store) {
        Set<String> out = new LinkedHashSet<>();
        for (String key : List.of("opportunities", "movedDown")) {
            if (insights.get(key) instanceof List<?> rows) {
                for (Object r : rows) {
                    if (r instanceof Map<?, ?> m && store.equals(str(m.get("store")))) {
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

    static void advise(String store, Path dir, Map<?, ?> insights, boolean write) throws Exception {
        String locale = primaryLocale(dir);
        if (locale == null) {
            return;
        }
        Path loc = dir.resolve(locale);
        String name = read(loc.resolve("name.txt"));
        String subtitle = read(loc.resolve("subtitle.txt"));
        String keywords = read(loc.resolve("keywords.txt"));
        String description = read(loc.resolve("description.txt"));
        List<String> terms = targetTerms(insights, store);
        System.out.println();
        System.out.println("== " + store + "/" + locale + " (primary)");
        if (terms.isEmpty()) {
            System.out.println("  no opportunities or falling terms for this store; nothing to change");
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
                if (!searched.contains(w)) {
                    missing.add(w);
                }
            }
            boolean inTitle = titleWords.containsAll(words(t));
            System.out.println("  \"" + t + "\": " + (missing.isEmpty()
                    ? (inTitle ? "already in the name or subtitle" : "indexed, but not in the name or subtitle, "
                            + "which weigh the most")
                    : "not indexed (" + String.join(", ", missing) + ")"));
        }
        if (store.equals("apple")) {
            String proposed = proposeAppleKeywords(keywords, titleWords, terms);
            if (proposed.equals(keywords)) {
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
            String t = lower(k).strip();
            if (t.isEmpty() || have.contains(t)) {
                continue;
            }
            Set<String> ws = words(t);
            if (!ws.isEmpty() && titleWords.containsAll(ws)) {
                continue;
            }
            out.add(t);
            have.add(t);
            have.addAll(ws);
        }
        for (String term : terms) {
            for (String w : words(term)) {
                if (titleWords.contains(w) || have.contains(w)) {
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
        if (Files.isDirectory(dir.resolve("en-US"))) {
            return "en-US";
        }
        try (var s = Files.list(dir)) {
            return s.filter(Files::isDirectory).map(x -> x.getFileName().toString()).sorted().findFirst().orElse(null);
        }
    }

    static String read(Path p) throws Exception {
        return Files.isRegularFile(p) ? Files.readString(p, StandardCharsets.UTF_8).strip() : "";
    }

    /// Lower-cased words of two letters or more, split on anything that is not a letter or digit.
    static Set<String> words(String s) {
        Set<String> out = new LinkedHashSet<>();
        for (String w : lower(s).split("[^\\p{L}\\p{N}]+")) {
            if (w.length() > 1) {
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
