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
package com.codename1.search;

import com.codename1.io.Storage;
import com.codename1.io.Util;
import com.codename1.security.Cipher;
import com.codename1.security.CryptoException;
import com.codename1.security.SecretKey;
import com.codename1.security.SecureRandom;
import com.codename1.security.SecureStorage;
import com.codename1.util.Base64;
import com.codename1.util.MathUtil;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// A private full text index kept on the device: an incremental inverted index over
/// [SearchDocument] passages, ranked with BM25, persisted encrypted with AES-GCM.
///
/// - **Queries** are words, `"quoted phrases"` (every phrase must match) and prefixes: a word
///   ending in `*`, and the last word of a query, which also matches as a prefix so results
///   follow typing. Words are folded and stemmed by [TextAnalyzer].
/// - **Ranking** is BM25 per passage, weighted by the passage's field (titles and headings
///   count more than body text, see [#setBoost(String, double)]); a document's score is its
///   best passage plus a share of the rest.
/// - **Incremental**: [#put(SearchDocument)] replaces one document's passages and
///   [#remove(String)] drops them; nothing else is re-indexed.
/// - **Hybrid**: when the application has an embedding model, it can attach a vector to each
///   passage ([#setVectors(String, float\[\]\[\])]) and rank with
///   [#search(String, float\[\], double, int)]. The index never computes or sends anything
///   itself.
/// - **At rest** the index is one AES-GCM sealed blob in [Storage], under a key that
///   [#deviceKey(String)] keeps in [SecureStorage]; no plain text term reaches the disk.
///
/// The class is not thread safe; use it from one thread, as the rest of the UI does.
public final class SearchIndex {
    private static final double K1 = 1.2;
    private static final double B = 0.75;
    private static final int SNIPPET_BEFORE = 8;
    private static final int SNIPPET_WORDS = 24;
    private static final byte[] MAGIC = {'C', 'S', 'X', '1'};
    private static final byte[] AAD = {'c', 'n', '1', '.', 's', 'e', 'a', 'r', 'c', 'h'};

    private static final class Entry {
        final String docId;
        final SearchDocument.Passage passage;
        final String[] surfaces;
        final String[] stems;
        final int[] starts;
        final int[] ends;
        float[] vector;

        Entry(String docId, SearchDocument.Passage passage) {
            this.docId = docId;
            this.passage = passage;
            List<TextAnalyzer.Token> tokens = TextAnalyzer.tokenize(passage.getText());
            int n = tokens.size();
            surfaces = new String[n];
            stems = new String[n];
            starts = new int[n];
            ends = new int[n];
            for (int i = 0; i < n; i++) {
                TextAnalyzer.Token t = tokens.get(i);
                surfaces[i] = t.surface;
                stems[i] = t.term;
                starts[i] = t.start;
                ends[i] = t.end;
            }
        }
    }

    private static final class Query {
        final List<String> words = new ArrayList<String>();
        final List<Boolean> prefix = new ArrayList<Boolean>();
        final List<String[]> phrases = new ArrayList<String[]>();
    }

    private final Map<String, Double> boosts = new HashMap<String, Double>();
    private final List<Entry> entries = new ArrayList<Entry>();
    // places in entries that removed passages left: a document saved over and over reuses them
    private final List<Integer> free = new ArrayList<Integer>();
    private final Map<String, SearchDocument> docs = new HashMap<String, SearchDocument>();
    private final Map<String, List<Integer>> docSlots = new HashMap<String, List<Integer>>();
    private final Map<String, Map<Integer, Integer>> terms = new HashMap<String, Map<Integer, Integer>>();
    private final Map<String, Map<Integer, Integer>> surfaces = new HashMap<String, Map<Integer, Integer>>();
    private final Map<String, double[]> fieldStats = new HashMap<String, double[]>();
    private int live;

    /// Creates an empty index with the default field weights.
    public SearchIndex() {
        boosts.put(SearchDocument.FIELD_TITLE, Double.valueOf(3));
        boosts.put(SearchDocument.FIELD_SLIDE_TITLE, Double.valueOf(2.5));
        boosts.put(SearchDocument.FIELD_HEADING, Double.valueOf(2));
        boosts.put(SearchDocument.FIELD_NAME, Double.valueOf(2));
        boosts.put(SearchDocument.FIELD_COMMENT, Double.valueOf(1.2));
        boosts.put(SearchDocument.FIELD_CELL, Double.valueOf(1));
        boosts.put(SearchDocument.FIELD_BODY, Double.valueOf(1));
    }

    /// Sets how much a field's matches weigh; an unknown field weighs 1.
    ///
    /// #### Parameters
    ///
    /// - `field`: the field
    /// - `boost`: the multiplier
    public void setBoost(String field, double boost) {
        boosts.put(field, Double.valueOf(boost));
    }

    /// Indexes a document, replacing any document indexed under its id.
    ///
    /// #### Parameters
    ///
    /// - `document`: the document, copied: adding a passage to it later changes nothing here until
    ///   it is put again
    public void put(SearchDocument document) {
        SearchDocument doc = document.copy();
        remove(doc.getId());
        List<SearchDocument.Passage> list = indexed(doc);
        List<Integer> slots = new ArrayList<Integer>(list.size());
        for (int i = 0; i < list.size(); i++) { // NOPMD ForLoopCanBeForeach - no iterator per word
            Entry e = new Entry(doc.getId(), list.get(i));
            int slot = free.isEmpty() ? entries.size() : free.remove(free.size() - 1).intValue();
            if (slot == entries.size()) {
                entries.add(e);
            } else {
                entries.set(slot, e);
            }
            slots.add(Integer.valueOf(slot));
            post(terms, e.stems, slot, 1);
            post(surfaces, e.surfaces, slot, 1);
            double[] st = stats(e.passage.getField());
            st[0] += e.stems.length;
            st[1]++;
            live++;
        }
        docs.put(doc.getId(), doc);
        docSlots.put(doc.getId(), slots);
    }

    /// Removes a document.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document id
    ///
    /// #### Returns
    ///
    /// true if it was indexed
    public boolean remove(String id) {
        List<Integer> slots = docSlots.remove(id);
        docs.remove(id);
        if (slots == null) {
            return false;
        }
        for (int i = 0; i < slots.size(); i++) { // NOPMD ForLoopCanBeForeach - no iterator per word
            int slot = slots.get(i).intValue();
            Entry e = entries.get(slot);
            post(terms, e.stems, slot, -1);
            post(surfaces, e.surfaces, slot, -1);
            double[] st = stats(e.passage.getField());
            st[0] -= e.stems.length;
            st[1]--;
            entries.set(slot, null);
            free.add(slots.get(i));
            live--;
        }
        return true;
    }

    /// Whether a document is indexed.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document id
    ///
    /// #### Returns
    ///
    /// true if it is
    public boolean contains(String id) {
        return docs.containsKey(id);
    }

    /// The number of indexed documents.
    ///
    /// #### Returns
    ///
    /// the count
    public int size() {
        return docs.size();
    }

    /// The passages of a document as indexed: its title first, when it has one, then its own
    /// passages. [#setVectors(String, float\[\]\[\])] takes vectors in this order.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document id
    ///
    /// #### Returns
    ///
    /// the passages, empty when the document is not indexed
    public List<SearchDocument.Passage> getIndexedPassages(String id) {
        SearchDocument d = docs.get(id);
        return d == null ? new ArrayList<SearchDocument.Passage>() : indexed(d);
    }

    /// Attaches embedding vectors to a document's passages, for hybrid ranking.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document id
    /// - `vectors`: one vector per passage of [#getIndexedPassages(String)], or null entries
    public void setVectors(String id, float[][] vectors) {
        List<Integer> slots = docSlots.get(id);
        if (slots == null || vectors == null) {
            return;
        }
        for (int i = 0; i < slots.size() && i < vectors.length; i++) {
            entries.get(slots.get(i).intValue()).vector = vectors[i];
        }
    }

    /// Searches, one hit per document, best first.
    ///
    /// #### Parameters
    ///
    /// - `query`: the query
    /// - `max`: the most hits to return
    ///
    /// #### Returns
    ///
    /// the hits
    public List<SearchHit> search(String query, int max) {
        return search(query, null, 0, max);
    }

    /// Searches with hybrid ranking: the BM25 score, scaled to the best hit, blended with the
    /// cosine similarity of each passage's vector to the query's.
    ///
    /// #### Parameters
    ///
    /// - `query`: the query
    /// - `queryVector`: the query's embedding, or null for lexical ranking only
    /// - `vectorWeight`: from 0 (lexical only) to 1 (vectors only)
    /// - `max`: the most hits to return
    ///
    /// #### Returns
    ///
    /// the hits, one per document
    public List<SearchHit> search(String query, float[] queryVector, double vectorWeight, int max) {
        Query q = parse(query);
        Map<Integer, Double> scores = rank(q, queryVector, vectorWeight);
        Map<String, double[]> perDoc = new HashMap<String, double[]>();
        for (Map.Entry<Integer, Double> me : scores.entrySet()) {
            Entry e = entries.get(me.getKey().intValue());
            double s = me.getValue().doubleValue();
            double[] d = perDoc.get(e.docId);
            if (d == null) {
                d = new double[]{s, 0, me.getKey().intValue()};
                perDoc.put(e.docId, d);
            } else if (s > d[0]) {
                d[1] += d[0];
                d[0] = s;
                d[2] = me.getKey().intValue();
            } else {
                d[1] += s;
            }
        }
        List<SearchHit> out = new ArrayList<SearchHit>();
        for (double[] d : perDoc.values()) {
            out.add(hit(q, (int) d[2], d[0] + 0.3 * d[1]));
        }
        return top(out, max);
    }

    /// Searches passages rather than documents: the retrieval step of asking a model about the
    /// indexed documents.
    ///
    /// #### Parameters
    ///
    /// - `query`: the query
    /// - `queryVector`: the query's embedding, or null
    /// - `vectorWeight`: from 0 to 1
    /// - `max`: the most passages to return
    ///
    /// #### Returns
    ///
    /// one hit per passage, best first
    public List<SearchHit> searchPassages(String query, float[] queryVector, double vectorWeight, int max) {
        Query q = parse(query);
        Map<Integer, Double> scores = rank(q, queryVector, vectorWeight);
        List<SearchHit> out = new ArrayList<SearchHit>();
        for (Map.Entry<Integer, Double> me : scores.entrySet()) {
            out.add(hit(q, me.getKey().intValue(), me.getValue().doubleValue()));
        }
        return top(out, max);
    }

    private static List<SearchHit> top(List<SearchHit> out, int max) {
        Collections.sort(out, new Comparator<SearchHit>() {
            @Override
            public int compare(SearchHit a, SearchHit b) {
                return Double.compare(b.getScore(), a.getScore());
            }
        });
        while (out.size() > Math.max(0, max)) {
            out.remove(out.size() - 1);
        }
        return out;
    }

    private Map<Integer, Double> rank(Query q, float[] qv, double weight) {
        Map<Integer, Double> total = new HashMap<Integer, Double>();
        Map<Integer, Integer> matched = new HashMap<Integer, Integer>();
        int parts = q.words.size() + q.phrases.size();
        for (int i = 0; i < q.words.size(); i++) {
            String w = q.words.get(i);
            Map<Integer, Double> s = scoreTerm(terms.get(TextAnalyzer.stem(w)));
            if (q.prefix.get(i).booleanValue()) {
                for (Map.Entry<String, Map<Integer, Integer>> sf : surfaces.entrySet()) {
                    if (sf.getKey().startsWith(w)) {
                        maxInto(s, scoreTerm(sf.getValue()));
                    }
                }
            }
            addInto(total, matched, s);
        }
        Set<Integer> phraseOk = null;
        for (int i = 0; i < q.phrases.size(); i++) {
            String[] ph = q.phrases.get(i);
            Map<Integer, Double> s = new HashMap<Integer, Double>();
            Map<Integer, Integer> first = terms.get(ph[0]);
            Set<Integer> ok = new HashSet<Integer>();
            if (first != null) {
                for (Map.Entry<Integer, Integer> fe : first.entrySet()) {
                    Integer slot = fe.getKey();
                    int tf = phraseCount(entries.get(slot.intValue()).stems, ph);
                    if (tf > 0) {
                        ok.add(slot);
                        s.put(slot, Double.valueOf(1.5 * ph.length * bm25(slot.intValue(), tf, first.size())));
                    }
                }
            }
            if (phraseOk == null) {
                phraseOk = ok;
            } else {
                phraseOk.retainAll(ok);
            }
            addInto(total, matched, s);
        }
        Map<Integer, Double> out = new HashMap<Integer, Double>();
        double best = 0;
        for (Map.Entry<Integer, Double> me : total.entrySet()) {
            if (phraseOk != null && !phraseOk.contains(me.getKey())) {
                continue;
            }
            // a passage matching more of the query beats one repeating a single word
            double s = me.getValue().doubleValue() * matched.get(me.getKey()).intValue() / parts;
            out.put(me.getKey(), Double.valueOf(s));
            best = Math.max(best, s);
        }
        if (qv == null || weight <= 0) {
            return out;
        }
        Map<Integer, Double> hybrid = new HashMap<Integer, Double>();
        for (int slot = 0; slot < entries.size(); slot++) {
            Entry e = entries.get(slot);
            if (e == null) {
                continue;
            }
            Integer key = Integer.valueOf(slot);
            Double lex = out.get(key);
            if (phraseOk != null && lex == null) {
                continue;
            }
            double cos = e.vector == null ? 0 : Math.max(0, cosine(qv, e.vector));
            double l = lex == null || best == 0 ? 0 : lex.doubleValue() / best;
            double s = (1 - weight) * l + weight * cos;
            if (lex != null || cos > 0.3) {
                hybrid.put(key, Double.valueOf(s));
            }
        }
        return hybrid;
    }

    private Map<Integer, Double> scoreTerm(Map<Integer, Integer> postings) {
        Map<Integer, Double> s = new HashMap<Integer, Double>();
        if (postings == null) {
            return s;
        }
        int df = postings.size();
        for (Map.Entry<Integer, Integer> me : postings.entrySet()) {
            s.put(me.getKey(), Double.valueOf(bm25(me.getKey().intValue(), me.getValue().intValue(), df)));
        }
        return s;
    }

    private double bm25(int slot, int tf, int df) {
        Entry e = entries.get(slot);
        double[] st = stats(e.passage.getField());
        double avg = st[1] <= 0 || st[0] <= 0 ? 1 : st[0] / st[1];
        double idf = MathUtil.log(1 + (live - df + 0.5) / (df + 0.5));
        Double boost = boosts.get(e.passage.getField());
        double b = boost == null ? 1 : boost.doubleValue();
        return b * idf * tf * (K1 + 1) / (tf + K1 * (1 - B + B * e.stems.length / avg));
    }

    private static void maxInto(Map<Integer, Double> into, Map<Integer, Double> from) {
        for (Map.Entry<Integer, Double> me : from.entrySet()) {
            Double old = into.get(me.getKey());
            if (old == null || old.doubleValue() < me.getValue().doubleValue()) {
                into.put(me.getKey(), me.getValue());
            }
        }
    }

    private static void addInto(Map<Integer, Double> total, Map<Integer, Integer> matched, Map<Integer, Double> s) {
        for (Map.Entry<Integer, Double> me : s.entrySet()) {
            Double old = total.get(me.getKey());
            total.put(me.getKey(), Double.valueOf((old == null ? 0 : old.doubleValue()) + me.getValue().doubleValue()));
            Integer m = matched.get(me.getKey());
            matched.put(me.getKey(), Integer.valueOf(m == null ? 1 : m.intValue() + 1));
        }
    }

    private static int phraseCount(String[] stems, String[] ph) {
        int count = 0;
        for (int i = 0; i + ph.length <= stems.length; i++) {
            int j = 0;
            while (j < ph.length && stems[i + j].equals(ph[j])) {
                j++;
            }
            if (j == ph.length) {
                count++;
            }
        }
        return count;
    }

    private static double cosine(float[] a, float[] b) {
        int n = Math.min(a.length, b.length);
        double dot = 0;
        double na = 0;
        double nb = 0;
        for (int i = 0; i < n; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return na == 0 || nb == 0 ? 0 : dot / Math.sqrt(na * nb);
    }

    private static Query parse(String query) {
        Query q = new Query();
        if (query == null) {
            return q;
        }
        int n = query.length();
        int i = 0;
        while (i < n) {
            char c = query.charAt(i);
            if (c == '"') {
                int close = query.indexOf('"', i + 1);
                int end = close < 0 ? n : close;
                List<TextAnalyzer.Token> t = TextAnalyzer.tokenize(query.substring(i + 1, end));
                if (!t.isEmpty()) {
                    String[] ph = new String[t.size()];
                    for (int k = 0; k < ph.length; k++) {
                        ph[k] = t.get(k).term;
                    }
                    q.phrases.add(ph);
                }
                i = end + 1;
            } else if (TextAnalyzer.isWordChar(c)) {
                int start = i;
                while (i < n && TextAnalyzer.isWordChar(query.charAt(i))) {
                    i++;
                }
                boolean star = i < n && query.charAt(i) == '*';
                String w = TextAnalyzer.fold(query.substring(start, i));
                if (w.length() > 0) {
                    // accents alone fold to nothing, which every word starts with
                    q.words.add(w);
                    q.prefix.add(star || i == n ? Boolean.TRUE : Boolean.FALSE);
                }
            } else {
                i++;
            }
        }
        return q;
    }

    private boolean matches(Query q, Entry e, int i) {
        for (int k = 0; k < q.words.size(); k++) {
            String w = q.words.get(k);
            if (e.stems[i].equals(TextAnalyzer.stem(w))
                    || (q.prefix.get(k).booleanValue() && e.surfaces[i].startsWith(w))) {
                return true;
            }
        }
        for (int k = 0; k < q.phrases.size(); k++) {
            String[] ph = q.phrases.get(k);
            for (int j = 0; j < ph.length; j++) { // NOPMD ForLoopCanBeForeach - no iterator per word
                if (e.stems[i].equals(ph[j])) {
                    return true;
                }
            }
        }
        return false;
    }

    private SearchHit hit(Query q, int slot, double score) {
        Entry e = entries.get(slot);
        int n = e.stems.length;
        String text = e.passage.getText();
        int first = -1;
        for (int i = 0; i < n && first < 0; i++) {
            if (matches(q, e, i)) {
                first = i;
            }
        }
        int from = first <= SNIPPET_BEFORE ? 0 : first - SNIPPET_BEFORE;
        int to = Math.min(n, from + SNIPPET_WORDS);
        String snippet;
        List<Integer> marks = new ArrayList<Integer>();
        if (n == 0) {
            snippet = text;
        } else {
            String lead = from > 0 ? "..." : "";
            int base = e.starts[from] - lead.length();
            snippet = lead + text.substring(e.starts[from], e.ends[to - 1]) + (to < n ? "..." : "");
            for (int i = from; i < to; i++) {
                if (matches(q, e, i)) {
                    marks.add(Integer.valueOf(e.starts[i] - base));
                    marks.add(Integer.valueOf(e.ends[i] - base));
                }
            }
        }
        int[] h = new int[marks.size()];
        for (int i = 0; i < h.length; i++) {
            h[i] = marks.get(i).intValue();
        }
        SearchDocument d = docs.get(e.docId);
        return new SearchHit(e.docId, d.getTitle(), e.passage.getLocation(), e.passage.getField(), text,
                snippet, h, score, d.isConfidential());
    }

    private double[] stats(String field) {
        double[] st = fieldStats.get(field);
        if (st == null) {
            st = new double[2];
            fieldStats.put(field, st);
        }
        return st;
    }

    private static void post(Map<String, Map<Integer, Integer>> map, String[] words, int slot, int delta) {
        Integer key = Integer.valueOf(slot);
        Set<String> seen = delta < 0 ? new HashSet<String>() : null;
        for (int i = 0; i < words.length; i++) { // NOPMD ForLoopCanBeForeach - no iterator per word
            Map<Integer, Integer> p = map.get(words[i]);
            if (delta > 0) {
                if (p == null) {
                    p = new HashMap<Integer, Integer>();
                    map.put(words[i], p);
                }
                Integer old = p.get(key);
                p.put(key, Integer.valueOf(old == null ? 1 : old.intValue() + 1));
            } else if (p != null && seen.add(words[i])) {
                p.remove(key);
                if (p.isEmpty()) {
                    map.remove(words[i]);
                }
            }
        }
    }

    private static List<SearchDocument.Passage> indexed(SearchDocument doc) {
        List<SearchDocument.Passage> list = new ArrayList<SearchDocument.Passage>();
        if (doc.getTitle().length() > 0) {
            list.add(new SearchDocument.Passage(SearchDocument.FIELD_TITLE, "", doc.getTitle()));
        }
        list.addAll(doc.getPassages());
        return list;
    }

    /// Serializes and seals the index with AES-GCM.
    ///
    /// #### Parameters
    ///
    /// - `key`: a 16, 24 or 32 byte AES key
    ///
    /// #### Returns
    ///
    /// the sealed bytes: a magic number, a random nonce and the cipher text with its tag
    public byte[] toEncryptedBytes(byte[] key) {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bo);
        try {
            out.writeInt(docs.size());
            for (SearchDocument d : docs.values()) {
                writeString(out, d.getId());
                writeString(out, d.getTitle());
                out.writeBoolean(d.isConfidential());
                List<SearchDocument.Passage> ps = d.getPassages();
                out.writeInt(ps.size());
                for (SearchDocument.Passage p : ps) {
                    writeString(out, p.getField());
                    writeString(out, p.getLocation());
                    writeString(out, p.getText());
                }
                List<Integer> slots = docSlots.get(d.getId());
                out.writeInt(slots.size());
                for (int i = 0; i < slots.size(); i++) { // NOPMD ForLoopCanBeForeach - no iterator per word
                    float[] v = entries.get(slots.get(i).intValue()).vector;
                    out.writeInt(v == null ? -1 : v.length);
                    for (int k = 0; v != null && k < v.length; k++) {
                        out.writeFloat(v[k]);
                    }
                }
            }
            out.flush();
        } catch (IOException ex) {
            // a ByteArrayOutputStream does not fail
            throw new IllegalStateException(ex.toString()); //NOPMD PreserveStackTrace - CLDC has no cause constructor
        }
        byte[] iv = SecureRandom.bytes(12);
        byte[] ct = Cipher.aesEncrypt(Cipher.AES_GCM, new SecretKey("AES", key), iv, AAD, bo.toByteArray());
        byte[] sealed = new byte[MAGIC.length + iv.length + ct.length];
        System.arraycopy(MAGIC, 0, sealed, 0, MAGIC.length);
        System.arraycopy(iv, 0, sealed, MAGIC.length, iv.length);
        System.arraycopy(ct, 0, sealed, MAGIC.length + iv.length, ct.length);
        return sealed;
    }

    /// Opens an index sealed by [#toEncryptedBytes(byte\[\])].
    ///
    /// #### Parameters
    ///
    /// - `sealed`: the sealed bytes
    /// - `key`: the key it was sealed with
    ///
    /// #### Returns
    ///
    /// the index
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the bytes are not an index or the key is wrong
    public static SearchIndex fromEncryptedBytes(byte[] sealed, byte[] key) throws IOException {
        int head = MAGIC.length + 12;
        if (sealed == null || sealed.length < head + 16) {
            throw new IOException("Not a search index");
        }
        for (int i = 0; i < MAGIC.length; i++) {
            if (sealed[i] != MAGIC[i]) {
                throw new IOException("Not a search index");
            }
        }
        byte[] iv = new byte[12];
        System.arraycopy(sealed, MAGIC.length, iv, 0, 12);
        byte[] ct = new byte[sealed.length - head];
        System.arraycopy(sealed, head, ct, 0, ct.length);
        byte[] plain;
        SecretKey sk = new SecretKey("AES", key);
        try {
            plain = Cipher.aesDecrypt(Cipher.AES_GCM, sk, iv, AAD, ct);
        } catch (CryptoException wrongKey) {
            // a platform without AES-GCM fails here too, and that is not a wrong key: one that
            // cannot seal throws its own error from this, whose output is discarded
            Cipher.aesEncrypt(Cipher.AES_GCM, sk, iv, AAD, new byte[1]);
            // the tag did not match: a different key, or bytes changed since they were sealed
            throw new IOException("The search index cannot be opened with this key"); //NOPMD PreserveStackTrace - CLDC has no cause constructor
        }
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(plain));
        SearchIndex index = new SearchIndex();
        int count = in.readInt();
        for (int d = 0; d < count; d++) {
            SearchDocument doc = new SearchDocument(readString(in), readString(in));
            doc.setConfidential(in.readBoolean());
            int ps = in.readInt();
            for (int i = 0; i < ps; i++) {
                doc.add(readString(in), readString(in), readString(in));
            }
            index.put(doc);
            // every vector costs at least its length and every float four bytes: a count
            // the rest of the file cannot hold is damage, not a size to allocate
            int vs = in.readInt();
            if (vs < 0 || vs > in.available() / 4) {
                throw new IOException("Damaged search index");
            }
            float[][] vectors = new float[vs][];
            for (int i = 0; i < vs; i++) {
                int len = in.readInt();
                if (len > in.available() / 4) {
                    throw new IOException("Damaged search index");
                }
                if (len >= 0) {
                    vectors[i] = new float[len];
                    for (int k = 0; k < len; k++) {
                        vectors[i][k] = in.readFloat();
                    }
                }
            }
            index.setVectors(doc.getId(), vectors);
        }
        return index;
    }

    /// Writes the sealed index to [Storage].
    ///
    /// #### Parameters
    ///
    /// - `storageName`: the storage entry
    /// - `key`: the AES key
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the storage cannot be written
    public void save(String storageName, byte[] key) throws IOException {
        // sealed before the entry is opened, which empties it: a key the cipher refuses
        // leaves the index saved before in place
        byte[] sealed = toEncryptedBytes(key);
        OutputStream out = Storage.getInstance().createOutputStream(storageName);
        try {
            out.write(sealed);
        } finally {
            out.close();
        }
    }

    /// Reads a sealed index from [Storage].
    ///
    /// #### Parameters
    ///
    /// - `storageName`: the storage entry
    /// - `key`: the AES key
    ///
    /// #### Returns
    ///
    /// the index, or an empty one when there is no entry or it cannot be opened with the key
    public static SearchIndex load(String storageName, byte[] key) {
        if (!Storage.getInstance().exists(storageName)) {
            return new SearchIndex();
        }
        try {
            InputStream in = Storage.getInstance().createInputStream(storageName);
            try {
                return fromEncryptedBytes(Util.readInputStream(in), key);
            } finally {
                in.close();
            }
        } catch (IOException ex) {
            // an index is a cache of the documents: when it cannot be read it is rebuilt
            return new SearchIndex();
        }
    }

    /// The device key an index is sealed with, created on first use and kept in
    /// [SecureStorage].
    ///
    /// #### Parameters
    ///
    /// - `account`: the secure storage entry
    ///
    /// #### Returns
    ///
    /// a 32 byte key, or null when the platform has no secure storage; the caller should then
    /// keep the index in memory only
    public static byte[] deviceKey(String account) {
        SecureStorage s = SecureStorage.getInstance();
        String stored = s.get(account);
        if (stored == null) {
            String fresh = Base64.encodeNoNewline(SecureRandom.bytes(32));
            stored = s.setIfAbsent(account, fresh);
        }
        if (stored == null) {
            return null;
        }
        try {
            byte[] key = Base64.decode(stored.getBytes("UTF-8"));
            return key != null && key.length == 32 ? key : null;
        } catch (IOException ex) {
            return null;
        }
    }

    private static void writeString(DataOutputStream out, String s) throws IOException {
        byte[] b = s.getBytes("UTF-8");
        out.writeInt(b.length);
        out.write(b);
    }

    private static String readString(DataInputStream in) throws IOException {
        int len = in.readInt();
        if (len < 0 || len > in.available()) {
            throw new IOException("Damaged search index");
        }
        byte[] b = new byte[len];
        in.readFully(b);
        return new String(b, "UTF-8");
    }
}
