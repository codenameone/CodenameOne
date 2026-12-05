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
package com.codenameone.examples.lingo.speech;

import java.util.ArrayList;
import java.util.List;

/// Scores how closely what the recognizer heard matches the phrase the
/// learner was asked to say, word by word.
///
/// A recognizer writes down words, not sounds, so this is a measure of
/// intelligibility: whether a native listener -- the recognizer, trained on
/// native speech -- understood each word. That is the bar a learner cares
/// about, and it needs no model of the language's phonology. The words are
/// aligned (an edit distance over words, where swapping one word for another
/// costs how different their letters are), so a dropped or extra word costs
/// one word and does not shift every word after it.
///
/// Comparison ignores case, accents and punctuation: recognizers disagree on
/// all three ("como" for "como" with an accent, no inverted question mark),
/// and a learner should not lose points for the recognizer's spelling. The
/// folding is done here, character by character, never with
/// `toLowerCase()`, which depends on the device's locale.
public final class PronunciationScorer {
    /// A word at or above this likeness was said well.
    public static final int GOOD = 80;
    /// A word at or above this likeness was close.
    public static final int CLOSE = 50;

    /// Accented Latin letters, and the plain letter each folds to.
    private static final String FOLD_FROM = "\u00c0\u00c1\u00c2\u00c3\u00c4\u00c5\u00c7\u00c8\u00c9\u00ca\u00cb\u00cc\u00cd\u00ce\u00cf\u00d1\u00d2\u00d3\u00d4\u00d5\u00d6\u00d9\u00da\u00db\u00dc\u00dd\u00e0\u00e1\u00e2\u00e3\u00e4\u00e5\u00e7\u00e8\u00e9\u00ea\u00eb\u00ec\u00ed\u00ee\u00ef\u00f1\u00f2\u00f3\u00f4\u00f5\u00f6\u00f9\u00fa\u00fb\u00fc\u00fd\u00ff\u0100\u0101\u0102\u0103\u0104\u0105\u0106\u0107\u0108\u0109\u010a\u010b\u010c\u010d\u010e\u010f\u0112\u0113\u0114\u0115\u0116\u0117\u0118\u0119\u011a\u011b\u011c\u011d\u011e\u011f\u0120\u0121\u0122\u0123\u0124\u0125\u0128\u0129\u012a\u012b\u012c\u012d\u012e\u012f\u0130\u0134\u0135\u0136\u0137\u0139\u013a\u013b\u013c\u013d\u013e\u0143\u0144\u0145\u0146\u0147\u0148\u014c\u014d\u014e\u014f\u0150\u0151\u0154\u0155\u0156\u0157\u0158\u0159\u015a\u015b\u015c\u015d\u015e\u015f\u0160\u0161\u0162\u0163\u0164\u0165\u0168\u0169\u016a\u016b\u016c\u016d\u016e\u016f\u0170\u0171\u0172\u0173\u0174\u0175\u0176\u0177\u0178\u0179\u017a\u017b\u017c\u017d\u017e";
    private static final String FOLD_TO = "aaaaaaceeeeiiiinooooouuuuyaaaaaaceeeeiiiinooooouuuuyyaaaaaaccccccccddeeeeeeeeeegggggggghhiiiiiiiiijjkkllllllnnnnnnoooooorrrrrrssssssssttttuuuuuuuuuuuuwwyyyzzzzzz";

    private PronunciationScorer() {
    }

    /// How one word of the target was said.
    public static final class Word {
        /// The word as the phrase spells it, for display.
        public final String text;
        /// What was heard in its place, folded; empty when nothing was.
        public final String heard;
        /// 0 to 100.
        public final int likeness;

        Word(String text, String heard, int likeness) {
            this.text = text;
            this.heard = heard;
            this.likeness = likeness;
        }

        public boolean good() {
            return likeness >= GOOD;
        }

        public boolean close() {
            return likeness >= CLOSE && likeness < GOOD;
        }
    }

    /// The outcome of one try.
    public static final class Result {
        /// 0 to 100.
        public final int score;
        public final List<Word> words;
        /// The transcript the score was taken from: the best of those offered.
        public final String heard;

        Result(int score, List<Word> words, String heard) {
            this.score = score;
            this.words = words;
            this.heard = heard;
        }

        /// The words said badly or not at all, for the tutor to explain.
        public List<Word> missed() {
            List<Word> out = new ArrayList<Word>();
            for (Word word : words) {
                if (!word.good()) {
                    out.add(word);
                }
            }
            return out;
        }
    }

    /// Scores `heard` and each of `alternatives` (a recognizer's other
    /// guesses, which may be null) against `target`, and keeps the best:
    /// the recognizer's first guess is its most likely, not necessarily the
    /// learner's. `confidence` (0 to 1, or below 0 when unknown) counts for a
    /// sixth of the score.
    public static Result score(String target, String heard, String[] alternatives,
            float confidence) {
        Result best = score(target, heard);
        if (alternatives != null) {
            for (String other : alternatives) {
                Result r = score(target, other);
                if (r.score > best.score) {
                    best = r;
                }
            }
        }
        if (confidence < 0 || confidence > 1 || best.score == 0) {
            return best;
        }
        int blended = Math.round(best.score * 5f / 6f + confidence * 100f / 6f);
        return new Result(Math.min(100, blended), best.words, best.heard);
    }

    /// Scores one transcript against `target`.
    public static Result score(String target, String heard) {
        List<String> shown = split(target, false);
        List<String> want = split(target, true);
        List<String> got = split(heard == null ? "" : heard, true);
        int n = want.size();
        int m = got.size();
        // cost[i][j]: aligning the first i target words with the first j
        // heard ones; a word missed or added costs 100, a swap 100 - likeness.
        int[][] cost = new int[n + 1][m + 1];
        for (int i = 0; i <= n; i++) {
            cost[i][0] = i * 100;
        }
        for (int j = 0; j <= m; j++) {
            cost[0][j] = j * 100;
        }
        for (int i = 1; i <= n; i++) {
            for (int j = 1; j <= m; j++) {
                int swap = cost[i - 1][j - 1] + 100 - likeness(want.get(i - 1), got.get(j - 1));
                int skip = Math.min(cost[i - 1][j], cost[i][j - 1]) + 100;
                cost[i][j] = Math.min(swap, skip);
            }
        }
        // Walk back to find what each target word was matched with.
        String[] matched = new String[n];
        int[] like = new int[n];
        int i = n;
        int j = m;
        while (i > 0 && j > 0) {
            int l = likeness(want.get(i - 1), got.get(j - 1));
            if (cost[i][j] == cost[i - 1][j - 1] + 100 - l) {
                matched[i - 1] = got.get(j - 1);
                like[i - 1] = l;
                i--;
                j--;
            } else if (cost[i][j] == cost[i - 1][j] + 100) {
                i--;
            } else {
                j--;
            }
        }
        List<Word> words = new ArrayList<Word>();
        int total = 0;
        for (int k = 0; k < n; k++) {
            words.add(new Word(k < shown.size() ? shown.get(k) : want.get(k),
                    matched[k] == null ? "" : matched[k], like[k]));
            total += like[k];
        }
        // Extra words the learner added count against them, a little.
        int extra = Math.max(0, m - n);
        int score = n == 0 ? 0 : Math.max(0, (total - extra * 25) / n);
        return new Result(Math.min(100, score), words, heard == null ? "" : heard);
    }

    /// 0 to 100: one minus the edit distance between the two folded words
    /// over the longer one's length.
    static int likeness(String a, String b) {
        if (a.equals(b)) {
            return 100;
        }
        int longest = Math.max(a.length(), b.length());
        if (longest == 0) {
            return 100;
        }
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int same = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1),
                        previous[j - 1] + same);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return Math.max(0, 100 - previous[b.length()] * 100 / longest);
    }

    /// The words of `text`: split on anything that is not a letter or a digit,
    /// an apostrophe joining the two sides ("m'appelle" is one word). Folded
    /// for comparing when `fold`, else as written, for showing.
    static List<String> split(String text, boolean fold) {
        List<String> out = new ArrayList<String>();
        StringBuilder word = new StringBuilder();
        StringBuilder shown = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\'' || c == '\u2019') {
                shown.append(c);
                continue;
            }
            int before = word.length();
            fold(c, word);
            if (word.length() > before) {
                shown.append(c);
            } else if (word.length() > 0) {
                out.add(fold ? word.toString() : shown.toString());
                word.setLength(0);
                shown.setLength(0);
            } else {
                shown.setLength(0);
            }
        }
        if (word.length() > 0) {
            out.add(fold ? word.toString() : shown.toString());
        }
        return out;
    }

    /// Appends `c` folded to plain lower-case ASCII -- nothing for a
    /// character that is not a letter or a digit. Letters outside Latin
    /// (Japanese, Cyrillic) are kept as they are: they have no case or
    /// accents to fold, and a recognizer writes them the same way.
    static void fold(char c, StringBuilder out) {
        if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9') {
            out.append(c);
            return;
        }
        if (c >= 'A' && c <= 'Z') {
            out.append((char) (c + ('a' - 'A')));
            return;
        }
        if (c < 0xC0) {
            return;
        }
        int at = FOLD_FROM.indexOf(c);
        if (at >= 0) {
            out.append(FOLD_TO.charAt(at));
            return;
        }
        switch (c) {
        case '\u00df':
            out.append("ss");
            return;
        case '\u00e6':
            out.append("ae");
            return;
        case '\u00c6':
            out.append("ae");
            return;
        case '\u0153':
            out.append("oe");
            return;
        case '\u0152':
            out.append("oe");
            return;
        case '\u00f8':
            out.append("o");
            return;
        case '\u00d8':
            out.append("o");
            return;
        case '\u0142':
            out.append("l");
            return;
        case '\u0141':
            out.append("l");
            return;
        case '\u0111':
            out.append("d");
            return;
        case '\u0110':
            out.append("d");
            return;
        default:
            break;
        }
        if (c >= 0x370 && Character.isLetterOrDigit(c)) {
            out.append(c);
        }
    }
}
