/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.messaging.support;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The help content the on-device assistant answers from: a small retrieval
/// index of passages, searched by words.
///
/// Add articles at startup; a long article is cut into passages of a few
/// paragraphs. Scoring is BM25 over ASCII-folded words, which needs no model
/// and runs anywhere. It suits the few hundred passages an app ships; a larger
/// knowledge base belongs on the backend.
///
/// ```java
/// SupportKnowledge kb = new SupportKnowledge();
/// kb.add("Sync", "Notes sync every time the app opens. To force a sync, pull down on the list.", null);
/// ```
public class SupportKnowledge {
    private static final int PASSAGE_CHARS = 900;
    private final List<Passage> passages = new ArrayList<Passage>();
    private final Map<String, Integer> documentFrequency = new HashMap<String, Integer>();
    private long totalWords;

    /// Adds an article, cut into passages.
    ///
    /// #### Parameters
    ///
    /// - `title`: shown to the model with each passage
    ///
    /// - `text`: the article
    ///
    /// - `url`: where the article lives, or null
    public synchronized void add(String title, String text, String url) {
        if (text == null) {
            return;
        }
        String t = title == null ? "" : title;
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + PASSAGE_CHARS);
            if (end < text.length()) {
                int para = text.lastIndexOf("\n\n", end);
                int dot = text.lastIndexOf(". ", end);
                int cut = para > start + PASSAGE_CHARS / 3 ? para : dot > start + PASSAGE_CHARS / 3 ? dot + 1 : end;
                end = cut;
            }
            String body = text.substring(start, end).trim();
            if (body.length() > 0) {
                addPassage(new Passage(t, body, url));
            }
            start = end;
        }
    }

    private void addPassage(Passage p) {
        p.words = words(p.title + " " + p.text);
        passages.add(p);
        totalWords += p.words.size();
        List<String> seen = new ArrayList<String>();
        for (String w : p.words) {
            if (!seen.contains(w)) {
                seen.add(w);
                Integer n = documentFrequency.get(w);
                documentFrequency.put(w, Integer.valueOf(n == null ? 1 : n.intValue() + 1));
            }
        }
    }

    /// How many passages the index holds.
    public synchronized int size() {
        return passages.size();
    }

    /// The best passages for a question, best first; passages sharing no word
    /// with it are left out.
    public synchronized List<Passage> search(String query, int limit) {
        List<Passage> out = new ArrayList<Passage>();
        if (passages.isEmpty() || query == null) {
            return out;
        }
        List<String> q = words(query);
        double avg = (double) totalWords / passages.size();
        double[] scores = new double[passages.size()];
        for (int i = 0; i < passages.size(); i++) {
            Passage p = passages.get(i);
            double s = 0;
            for (String term : q) {
                int tf = 0;
                for (String w : p.words) {
                    if (w.equals(term)) {
                        tf++;
                    }
                }
                if (tf == 0) {
                    continue;
                }
                Integer df = documentFrequency.get(term);
                double n = df == null ? 0 : df.intValue();
                double idf = Math.max(0.01, log((passages.size() - n + 0.5) / (n + 0.5) + 1));
                s += idf * (tf * 2.2) / (tf + 1.2 * (0.25 + 0.75 * p.words.size() / avg));
            }
            scores[i] = s;
        }
        for (int k = 0; k < limit; k++) {
            int best = -1;
            for (int i = 0; i < scores.length; i++) {
                if (scores[i] > 0 && (best < 0 || scores[i] > scores[best])) {
                    best = i;
                }
            }
            if (best < 0) {
                break;
            }
            out.add(passages.get(best));
            scores[best] = 0;
        }
        return out;
    }

    /// Natural log without java.lang.Math.log, which the device runtimes lack.
    static double log(double x) {
        return com.codename1.util.MathUtil.log(x);
    }

    private static final String[] STOP = {"the", "a", "an", "is", "are", "to", "of", "and", "or",
        "in", "on", "for", "it", "i", "my", "me", "do", "how", "can", "what", "with", "this", "that"};

    /// Lower-case ASCII words of two or more letters, stop words removed.
    static List<String> words(String s) {
        List<String> out = new ArrayList<String>();
        StringBuilder w = new StringBuilder();
        for (int i = 0; i <= s.length(); i++) {
            char c = i < s.length() ? s.charAt(i) : ' ';
            if (c >= 'A' && c <= 'Z') {
                c = (char) (c + ('a' - 'A'));
            }
            if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c > 127 && (Character.isLetter(c) || Character.isDigit(c))) {
                w.append(c);
            } else if (w.length() > 0) {
                String word = w.toString();
                w.setLength(0);
                if (word.length() > 1 && !stop(word)) {
                    out.add(word.length() > 4 && word.endsWith("s") ? word.substring(0, word.length() - 1) : word);
                }
            }
        }
        return out;
    }

    private static boolean stop(String w) {
        for (String s : STOP) {
            if (s.equals(w)) {
                return true;
            }
        }
        return false;
    }

    /// One searchable passage.
    public static final class Passage {
        private final String title;
        private final String text;
        private final String url;
        List<String> words;

        Passage(String title, String text, String url) {
            this.title = title;
            this.text = text;
            this.url = url;
        }

        /// The article's title.
        public String getTitle() {
            return title;
        }

        /// The passage.
        public String getText() {
            return text;
        }

        /// The article's address, or null.
        public String getUrl() {
            return url;
        }
    }
}
