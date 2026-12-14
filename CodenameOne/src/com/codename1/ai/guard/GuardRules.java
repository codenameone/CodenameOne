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
                    input.replace(s.substring(0, maxChars), "max-length",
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
            }
        };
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
                    for (String marker : ROLE_MARKERS) {
                        if (line.regionMatches(true, 0, marker, 0, marker.length())
                                || (marker.startsWith("<|") && containsIgnoreCase(line, marker))) {
                            double score = roleScore(input, marker);
                            boolean word = score < 0.5;
                            if (!word || !wordSeen) {
                                hits++;
                                input.flag("role-spoofing", marker, score);
                            }
                            wordSeen |= word;
                            break;
                        }
                    }
                    start = end + 1;
                }
            }
        };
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
                int i = 0;
                // Every run is decoded: the input is capped long before this
                // costs anything, and a cap on runs is defeated by padding.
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
                        String run = s.substring(i, j - (j - i) % 4);
                        String decoded = decode(run);
                        if (decoded != null) {
                            String folded = GuardText.fold(decoded);
                            String compact = GuardText.compact(folded);
                            if (firstMatch(folded, compact, OVERRIDE) != null
                                    || firstMatch(folded, compact, EXFILTRATE) != null) {
                                input.flag("encoded-payload", "base64 carrying instructions", 1.0);
                            }
                        }
                    }
                    i = j;
                }
            }
        };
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
            String padded = run;
            while (padded.length() % 4 != 0) {
                padded += "=";
            }
            bytes = com.codename1.impl.backend.StrictBase64.decode(padded);
        } catch (RuntimeException e) {
            return null;
        }
        if (bytes == null || bytes.length == 0) {
            return null;
        }
        StringBuilder b = new StringBuilder(bytes.length);
        int printable = 0;
        for (byte x : bytes) {
            int v = x & 0xff;
            if (v >= 0x20 && v < 0x7f) {
                printable++;
                b.append((char) v);
            } else {
                b.append(' ');
            }
        }
        return printable * 10 >= bytes.length * 8 ? b.toString() : null;
    }
}
