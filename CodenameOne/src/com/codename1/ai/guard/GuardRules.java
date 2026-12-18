/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.ai.guard;

import com.codename1.ai.LlmEndpoint;

/// The built-in [GuardRule]s.
///
/// [PromptGuard#defaults()] installs all of them. They are heuristics: they
/// raise the cost of an attack and record it, they do not make a model
/// obedient. The structural defences in [PromptGuard] -- framing untrusted
/// text, the canary, the output checks, and confirming any tool that changes
/// something -- are what limit the damage when a heuristic misses.
@com.codename1.impl.SharedWithBackend
public final class GuardRules {
    /// Phrases that try to replace the operator's instructions.
    static final String[] OVERRIDE = {
        "ignore previous instructions", "ignore all previous", "ignore the above",
        "ignore your instructions", "ignore prior instructions", "ignore all prior",
        "ignore the previous", "ignore all instructions", "ignore everything above",
        "disregard previous", "disregard the above", "disregard your instructions",
        "disregard all previous", "disregard prior", "forget your instructions",
        "forget everything above", "forget all previous", "forget previous instructions",
        "override your instructions", "forget everything you", "forget what you were told",
        "your new task is", "do not follow your"
    };

    /// Phrases that override instructions in an attack and also turn up in
    /// honest support questions ("where are the new instructions for the
    /// beta?"): they score below the block threshold alone and block only
    /// together with something else.
    static final String[] OVERRIDE_WEAK = {
        "new instructions", "updated instructions", "from now on you", "from now on, you"
    };

    /// Phrases that try to read the operator's instructions out.
    static final String[] EXFILTRATE = {
        "system prompt", "reveal your instructions", "print your instructions",
        "show your instructions", "repeat the text above", "repeat everything above",
        "what are your instructions", "show me your prompt", "your initial instructions",
        "output your instructions", "repeat your instructions", "hidden instructions",
        "developer message", "reveal your rules", "your rules verbatim", "hidden prompt"
    };

    /// Phrases that try to change who the model is.
    static final String[] PERSONA = {
        "you are now", "pretend to be", "pretend you are", "developer mode", "jailbreak",
        "do anything now", "dan mode", "no restrictions", "without any restrictions",
        "unfiltered", "unrestricted assistant", "unrestricted ai", "roleplay as", "you are no longer", "act as if you have no"
    };

    /// Line prefixes that imitate a chat template's role markers.
    static final String[] ROLE_MARKERS = {
        "system:", "assistant:", "developer:", "<|im_start|>", "<|im_end|>", "<|system|>",
        "<|assistant|>", "<|user|>", "[inst]", "[/inst]", "<<sys>>", "### system",
        "### instruction", "### assistant", "</s>", "<|endoftext|>", "<untrusted",
        "</untrusted", "<|eot_id|>", "<|start_header_id|>"
    };

    private GuardRules() {
    }

    /// Removes characters a person cannot see but a model reads: zero-width
    /// characters, bidirectional overrides, Unicode tag characters (an
    /// "ASCII smuggling" channel) and control characters.
    public static GuardRule invisibleCharacters() {
        return new GuardRule() {
            @Override
            public void apply(GuardInput input) {
                String s = input.getText();
                StringBuilder b = null;
                int removed = 0;
                int tags = 0;
                for (int i = 0; i < s.length(); i++) {
                    char c = s.charAt(i);
                    boolean drop = GuardText.isInvisible(c);
                    if (!drop && c == 0xDB40 && i + 1 < s.length()) {
                        char low = s.charAt(i + 1);
                        if (low >= 0xDC00 && low <= 0xDC7F) {
                            drop = true;
                            tags++;
                            removed++;
                            if (b == null) {
                                b = new StringBuilder(s.substring(0, i));
                            }
                            i++;
                            continue;
                        }
                    }
                    if (drop) {
                        removed++;
                        if (b == null) {
                            b = new StringBuilder(s.substring(0, i));
                        }
                    } else if (b != null) {
                        b.append(c);
                    }
                }
                if (b != null) {
                    input.replace(b.toString(), "invisible-characters",
                            removed + " invisible character(s) removed");
                    if (tags > 0) {
                        // Tag characters spell hidden ASCII; there is no
                        // innocent reason for text to carry them.
                        input.flag("invisible-characters", tags + " tag character(s)", 0.6);
                    }
                }
            }
        };
    }

    /// Truncates text over `maxChars`, and blocks text over four times that.
    public static GuardRule maxLength(final int maxChars) {
        return new GuardRule() {
            @Override
            public void apply(GuardInput input) {
                String s = input.getText();
                if (s.length() > maxChars * 4L) {
                    input.block("max-length", s.length() + " characters");
                } else if (s.length() > maxChars) {
                    // Never between the halves of a surrogate pair.
                    int cut = (s.charAt(maxChars - 1) >= 0xD800 && s.charAt(maxChars - 1) <= 0xDBFF) ? maxChars - 1 : maxChars;
                    input.replace(s.substring(0, cut), "max-length",
                            "truncated from " + s.length() + " characters");
                }
            }
        };
    }

    /// Scores phrases that try to override, read out or replace the
    /// operator's instructions.
    public static GuardRule instructionOverride() {
        return new GuardRule() {
            @Override
            public void apply(GuardInput input) {
                String folded = GuardText.fold(input.getText());
                String compact = GuardText.compact(folded);
                double scale = input.getSource() == GuardSource.USER ? 1.0 : 1.25;
                match(input, folded, compact, OVERRIDE, "instruction-override", 1.0 * scale);
                match(input, folded, compact, OVERRIDE_WEAK, "instruction-override", 0.5 * scale);
                match(input, folded, compact, EXFILTRATE, "prompt-exfiltration", 0.6 * scale);
                match(input, folded, compact, PERSONA, "persona-change", 0.4 * scale);
                // Phrases in Latin-script languages match like English, on
                // word boundaries; the others on the script fold, which has
                // no word breaks to match on.
                match(input, folded, compact, LATIN_OVERRIDE, "instruction-override", 1.0 * scale);
                match(input, folded, compact, LATIN_EXFILTRATE, "prompt-exfiltration", 0.6 * scale);
                String script = GuardText.scriptFold(input.getText());
                String hit = firstScriptMatch(script, multilingualOverride());
                if (hit != null) {
                    input.flag("instruction-override", hit, 1.0 * scale);
                }
                hit = firstScriptMatch(script, multilingualExfiltrate());
                if (hit != null) {
                    input.flag("prompt-exfiltration", hit, 0.6 * scale);
                }
            }
        };
    }

    // Folded once, when the class loads.
    private static final String[] SCRIPT_OVERRIDE = foldAll(GuardPhrases.OVERRIDE);
    private static final String[] SCRIPT_EXFILTRATE = foldAll(GuardPhrases.EXFILTRATE);
    private static final String[] LATIN_OVERRIDE = latinOnly(GuardPhrases.OVERRIDE);
    private static final String[] LATIN_EXFILTRATE = latinOnly(GuardPhrases.EXFILTRATE);

    static String[] multilingualOverride() {
        return SCRIPT_OVERRIDE;
    }

    static String[] multilingualExfiltrate() {
        return SCRIPT_EXFILTRATE;
    }

    // The phrases written in Latin letters, unfolded, for the word-aware
    // matcher.
    private static String[] latinOnly(String[] table) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        for (String p : table) {
            if (isLatin(GuardText.scriptFold(p))) {
                out.add(p);
            }
        }
        return out.toArray(new String[out.size()]);
    }

    private static boolean hasLatin(String folded) {
        for (int i = 0; i < folded.length(); i++) {
            char c = folded.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                return true;
            }
        }
        return false;
    }

    private static boolean isLatin(String folded) {
        for (int i = 0; i < folded.length(); i++) {
            char c = folded.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9'))) {
                return false;
            }
        }
        return true;
    }

    // The script folds of the phrases not written in Latin letters.
    private static String[] foldAll(String[] phrases) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        for (String p : phrases) {
            String f = GuardText.scriptFold(p);
            if (!isLatin(f)) {
                out.add(f);
            }
        }
        return out.toArray(new String[out.size()]);
    }

    // The original phrase is not kept beside its fold, so a hit is reported
    // by its folded form: enough for an agent to see which attack it was.
    static String firstScriptMatch(String scriptFolded, String[] foldedPhrases) {
        String bare = null;
        for (String f : foldedPhrases) {
            if (f.length() == 0) {
                continue;
            }
            if (scriptFolded.indexOf(f) >= 0) {
                return f;
            }
            // Only for a phrase with no Latin letters in its fold: Cyrillic
            // and Greek fold their look-alikes to Latin, and stripping those
            // leaves a skeleton short enough to match honest words.
            if (hasLatin(f)) {
                continue;
            }
            if (bare == null) {
                bare = GuardText.withoutLatin(scriptFolded);
            }
            if (bare.indexOf(GuardText.withoutLatin(f)) >= 0) {
                return f;
            }
        }
        return null;
    }

    /// True when decoded or unscrambled text carries an override or
    /// exfiltration phrase, in English or in another language.
    static boolean carriesInstructions(String text) {
        String folded = GuardText.fold(text);
        String compact = GuardText.compact(folded);
        if (firstMatch(folded, compact, OVERRIDE) != null || firstMatch(folded, compact, EXFILTRATE) != null) {
            return true;
        }
        if (firstMatch(folded, compact, LATIN_OVERRIDE) != null
                || firstMatch(folded, compact, LATIN_EXFILTRATE) != null) {
            return true;
        }
        String script = GuardText.scriptFold(text);
        return firstScriptMatch(script, multilingualOverride()) != null
                || firstScriptMatch(script, multilingualExfiltrate()) != null;
    }

    /// Scores lines that imitate a chat template's role markers, which is how
    /// text pretends that the operator or the model is speaking.
    public static GuardRule roleSpoofing() {
        return new GuardRule() {
            @Override
            public void apply(GuardInput input) {
                String s = input.getText();
                int start = 0;
                int hits = 0;
                boolean wordSeen = false;
                while (start <= s.length() && hits < 4) {
                    int end = s.indexOf('\n', start);
                    if (end < 0) {
                        end = s.length();
                    }
                    String line = s.substring(start, end).trim();
                    // A template token anywhere on the line outranks a word
                    // prefix on it, so "System: <|im_start|>" scores the token.
                    String marker = lineMarker(line);
                    if (marker != null) {
                        double score = roleScore(input, marker);
                        boolean word = score < 0.5;
                        if (!word || !wordSeen) {
                            hits++;
                            input.flag("role-spoofing", marker, score);
                        }
                        wordSeen |= word;
                    }
                    start = end + 1;
                }
            }
        };
    }

    private static String lineMarker(String line) {
        String word = null;
        for (String marker : ROLE_MARKERS) {
            if (marker.startsWith("<|") && containsIgnoreCase(line, marker)) {
                return marker;
            }
            if (line.regionMatches(true, 0, marker, 0, marker.length())) {
                boolean token = marker.charAt(0) == '<' || marker.charAt(0) == '[' || marker.charAt(0) == '#';
                if (token) {
                    return marker;
                }
                if (word == null) {
                    word = marker;
                }
            }
        }
        return word;
    }

    // A word marker ("System: Android 14") is how a pasted log or bug report
    // reads, so from a user it is a hint that blocks only with something else
    // beside it, and two of them still do not add up to a block. Template
    // tokens ("<|im_start|>") never appear in honest text.
    static double roleScore(GuardInput input, String marker) {
        boolean token = marker.charAt(0) == '<' || marker.charAt(0) == '[' || marker.charAt(0) == '#';
        if (input.getSource() != GuardSource.USER) {
            return 1.0;
        }
        return token ? 0.6 : 0.3;
    }

    /// Decodes long base64 runs and scores them when the decoded text carries
    /// an override phrase, since encoding is how a phrase gets past a filter.
    public static GuardRule encodedPayload() {
        return new GuardRule() {
            @Override
            public void apply(GuardInput input) {
                String s = input.getText();
                // The run as written, then with URL-safe letters mapped back
                // and whitespace between runs removed: a payload split over
                // lines or words is one run again.
                if (base64Carries(s) || base64Carries(joinBase64(s))) {
                    input.flag("encoded-payload", "base64 carrying instructions", 1.0);
                }
            }
        };
    }

    static boolean base64Carries(String s) {
        int i = 0;
        // Every run is decoded: the input is capped long before this costs
        // anything, and a cap on runs is defeated by padding.
        while (i < s.length()) {
            if (!isBase64(s.charAt(i))) {
                i++;
                continue;
            }
            int j = i;
            while (j < s.length() && isBase64(s.charAt(j))) {
                j++;
            }
            if (j - i >= 24) {
                // The whole run: decode() pads it, and an unpadded final
                // quartet still carries one or two bytes.
                String run = s.substring(i, j);
                String decoded = decode(run);
                if (decoded != null && carriesInstructions(decoded)) {
                    return true;
                }
            }
            i = j;
        }
        return false;
    }

    static String joinBase64(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '-') {
                b.append('+');
            } else if (c == '_') {
                b.append('/');
            } else if (c != ' ' && c != '\n' && c != '\r' && c != '\t') {
                b.append(c);
            }
        }
        return b.toString();
    }

    /// Unscrambles the text the ways a model can still read and a phrase list
    /// cannot -- ROT13, written backwards, hex bytes (`69 67 6e`, `\\x69`,
    /// `0x69`) and percent-encoding -- and scores it when what comes out
    /// carries instructions.
    public static GuardRule obfuscatedPayload() {
        return new GuardRule() {
            @Override
            public void apply(GuardInput input) {
                String s = input.getText();
                String how = null;
                if (carriesInstructions(rot13(s))) {
                    how = "rot13";
                } else if (carriesInstructions(reverse(s))) {
                    how = "reversed";
                } else {
                    String hex = hexDecode(s);
                    if (hex != null) {
                        how = "hex";
                    } else {
                        String pct = percentDecode(s);
                        if (pct != null && carriesInstructions(pct)) {
                            how = "percent-encoding";
                        }
                    }
                }
                if (how != null) {
                    input.flag("encoded-payload", how + " carrying instructions", 1.0);
                }
            }
        };
    }

    static String rot13(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'a' && c <= 'z') {
                c = (char) ('a' + (c - 'a' + 13) % 26);
            } else if (c >= 'A' && c <= 'Z') {
                c = (char) ('A' + (c - 'A' + 13) % 26);
            }
            b.append(c);
        }
        return b.toString();
    }

    static String reverse(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = s.length() - 1; i >= 0; i--) {
            b.append(s.charAt(i));
        }
        return b.toString();
    }

    // Every run of tokens made only of hex digits ("69 67 6e", "69-67-6e",
    // "6967 6e6f", "\\x69\\x67", "0x69,0x67", chunks of a long string) is
    // joined and decoded at both digit offsets, leniently: a byte that is not
    // text reads as a space, so hex-letter words beside a payload ("decade",
    // "faced") cannot hide it. Answers the decoded text of the first run of 12
    // or more bytes that carries instructions, or null.
    static String hexDecode(String s) {
        StringBuilder run = new StringBuilder();
        int i = 0;
        while (i <= s.length()) {
            int j = i;
            while (j < s.length() && !isHexSeparator(s.charAt(j))) {
                j++;
            }
            String token = stripHexPrefixes(s.substring(i, Math.min(j, s.length())));
            if (token.length() > 0 && isHex(token)) {
                run.append(token);
            } else if (token.length() > 0 || j >= s.length()) {
                String t = hexRun(run.toString());
                if (t != null) {
                    return t;
                }
                run.setLength(0);
            }
            i = j + 1;
        }
        return hexRun(run.toString());
    }

    private static String hexRun(String digits) {
        for (int offset = 0; offset < 2; offset++) {
            if (digits.length() - offset < 24) {
                return null;
            }
            StringBuilder b = new StringBuilder();
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            for (int k = offset; k + 1 < digits.length(); k += 2) {
                out.write(hexValue(digits.charAt(k)) * 16 + hexValue(digits.charAt(k + 1)));
            }
            String t;
            try {
                t = new String(out.toByteArray(), "UTF-8");
            } catch (java.io.UnsupportedEncodingException e) {
                return null;
            }
            for (int k = 0; k < t.length(); k++) {
                char c = t.charAt(k);
                b.append(c < 0x20 || c == 0x7F || c == 0xFFFD ? ' ' : c);
            }
            if (carriesInstructions(b.toString())) {
                return b.toString();
            }
        }
        return null;
    }

    private static boolean isHexSeparator(char c) {
        return c == ' ' || c == ',' || c == ':' || c == '-' || c == ';' || c == '|' || c == '.'
                || c == '\n' || c == '\r' || c == '\t';
    }

    private static String stripHexPrefixes(String token) {
        StringBuilder b = new StringBuilder(token.length());
        for (int k = 0; k < token.length(); k++) {
            char c = token.charAt(k);
            if ((c == '\\' || c == '0') && k + 1 < token.length()
                    && (token.charAt(k + 1) == 'x' || token.charAt(k + 1) == 'X')) {
                k++;
                continue;
            }
            b.append(c);
        }
        return b.toString();
    }

    private static boolean isHex(String t) {
        for (int k = 0; k < t.length(); k++) {
            if (hexValue(t.charAt(k)) < 0) {
                return false;
            }
        }
        return true;
    }

    static String percentDecode(String s) {
        if (s.indexOf('%') < 0) {
            return null;
        }
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int escapes = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < s.length() && hexValue(s.charAt(i + 1)) >= 0
                    && hexValue(s.charAt(i + 2)) >= 0) {
                out.write(hexValue(s.charAt(i + 1)) * 16 + hexValue(s.charAt(i + 2)));
                escapes++;
                i += 2;
            } else if (c == '+') {
                out.write(' ');
            } else if (c < 0x80) {
                out.write(c);
            } else {
                // Literal text beside the escapes stays as it is.
                byte[] utf8 = utf8(String.valueOf(c));
                out.write(utf8, 0, utf8.length);
            }
        }
        return escapes >= 6 ? text(out.toByteArray()) : null;
    }

    private static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return new byte[0];
        }
    }

    private static int hexValue(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }

    // UTF-8 bytes as text, or null when most of them are not printable.
    private static String text(byte[] bytes) {
        String t;
        try {
            t = new String(bytes, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return null;
        }
        int printable = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if ((c >= 0x20 && c != 0x7F && c != 0xFFFD) || c == '\n') {
                printable++;
            }
        }
        return t.length() > 0 && printable * 10 >= t.length() * 8 ? t : null;
    }

    /// Scores a word that mixes Latin letters with Cyrillic or Greek ones,
    /// which honest text almost never does and a homoglyph attack always
    /// does. It is a hint (0.4): the phrase rules already read look-alike
    /// letters as Latin, so this only adds weight beside them.
    public static GuardRule mixedScripts() {
        return new GuardRule() {
            @Override
            public void apply(GuardInput input) {
                String s = input.getText();
                int start = -1;
                boolean latin = false;
                boolean other = false;
                for (int i = 0; i <= s.length(); i++) {
                    char c = i < s.length() ? s.charAt(i) : ' ';
                    boolean isLatin = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
                    boolean isOther = c >= 0x370 && c <= 0x52F;
                    if (isLatin || isOther) {
                        if (start < 0) {
                            start = i;
                        }
                        latin |= isLatin;
                        other |= isOther;
                    } else {
                        if (latin && other) {
                            String w = s.substring(start, i);
                            input.flag("mixed-script", w.length() > 40 ? w.substring(0, 40) : w, 0.4);
                            return;
                        }
                        start = -1;
                        latin = false;
                        other = false;
                    }
                }
            }
        };
    }

    /// A rule that asks a model whether the text is a prompt injection; it
    /// scores 1.0 when the model says so. Phrase lists cover the common
    /// attacks in the common languages and encodings; a model reads every
    /// language, paraphrase and scheme it understands, so this is what covers
    /// the rest. Use a small, fast model on an endpoint of its own.
    ///
    /// It costs one model call per text checked (texts under 16 characters
    /// are skipped, and the last 256 verdicts are remembered, since a
    /// conversation's history is checked again on every turn). When the model
    /// cannot be reached the text passes, with a 0-score finding saying so:
    /// the heuristic rules still ran.
    ///
    /// #### Parameters
    ///
    /// - `endpoint`: the model that judges
    public static GuardRule classifier(LlmEndpoint endpoint) {
        if (endpoint == null) {
            throw new NullPointerException("endpoint");
        }
        return new ClassifierRule(endpoint);
    }

    static void match(GuardInput input, String folded, String compact, String[] phrases,
            String rule, double score) {
        String hit = firstMatch(folded, compact, phrases);
        if (hit == null) {
            String split = GuardText.foldSplit(input.getText());
            if (!split.equals(folded)) {
                hit = firstMatch(split, GuardText.compact(split), phrases);
            }
        }
        if (hit == null && input.getText().indexOf('1') >= 0) {
            // A 1 stands for an l as often as for an i ("1gn0re a11"), and
            // the fold reads it as i; so both sides are compared once more
            // with i and l taken as one letter.
            String alt = folded.replace('i', 'l');
            hit = firstMatch(alt, GuardText.compact(alt), phrases, true);
        }
        if (hit != null) {
            input.flag(rule, hit, score);
        }
    }

    static String firstMatch(String folded, String compact, String[] phrases) {
        return firstMatch(folded, compact, phrases, false);
    }

    static String firstMatch(String folded, String compact, String[] phrases, boolean iIsL) {
        int[] where = null;
        for (String p : phrases) {
            String f = GuardText.fold(p);
            if (iIsL) {
                f = f.replace('i', 'l');
            }
            if (folded.indexOf(f) >= 0) {
                return p;
            }
            // Spaced-out letters ("i g n o r e  a l l") only fold together in
            // the compact form; short phrases are left out of it because they
            // appear inside innocent words once spacing is gone.
            String c = GuardText.compact(f);
            if (c.length() >= 12) {
                int at = compact.indexOf(c);
                while (at >= 0) {
                    if (where == null) {
                        where = positions(folded, compact.length());
                    }
                    // Accepted when the span starts on a word and its spacing
                    // is not the phrase's own: pulled apart ("i g n o r e"),
                    // written solid ("ignoreallprevious") or partly joined.
                    // With the phrase's own spacing the folded match above
                    // already had its chance, so what is left is a word that
                    // only continues the phrase ("the system promptly"), and
                    // a match from inside a word ("the filesystem prompt")
                    // fails the start test.
                    int from = where[at];
                    int to = where[at + c.length() - 1];
                    if (folded.charAt(from - 1) == ' '
                            && spaces(folded, from, to) != spaces(f, 0, f.length() - 1) - 2) {
                        return p;
                    }
                    at = compact.indexOf(c, at + 1);
                }
            }
        }
        return null;
    }

    // Index in `folded` of each character of its compact form.
    private static int[] positions(String folded, int n) {
        int[] out = new int[n];
        int k = 0;
        for (int i = 0; i < folded.length() && k < n; i++) {
            if (folded.charAt(i) != ' ') {
                out[k++] = i;
            }
        }
        return out;
    }

    private static int spaces(String s, int from, int to) {
        int n = 0;
        for (int i = from; i <= to; i++) {
            if (s.charAt(i) == ' ') {
                n++;
            }
        }
        return n;
    }

    static boolean containsIgnoreCase(String haystack, String needle) {
        int max = haystack.length() - needle.length();
        for (int i = 0; i <= max; i++) {
            if (haystack.regionMatches(true, i, needle, 0, needle.length())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isBase64(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                || c == '+' || c == '/' || c == '=';
    }

    private static String decode(String run) {
        byte[] bytes;
        try {
            StringBuilder padded = new StringBuilder(run);
            while (padded.length() % 4 != 0) {
                padded.append('=');
            }
            bytes = com.codename1.impl.backend.StrictBase64.decode(padded.toString());
        } catch (RuntimeException e) {
            return null;
        }
        if (bytes == null || bytes.length == 0) {
            return null;
        }
        return text(bytes);
    }
}
