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
package com.codename1.ai.rag;

import com.codename1.ai.LlmEndpoint;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Documents a model answers from: retrieval-augmented generation.
///
/// Documents are cut into passages by a [Chunker], embedded when an
/// embedding endpoint is configured, and kept in a [VectorStore]. Without an embedder,
/// or when the embedder cannot be reached, [#search(String, int)] ranks
/// passages lexically (BM25), which needs no model at all and is a good answer
/// for a small product FAQ.
///
/// ```java
/// import com.codename1.ai.LlmEndpoint;
/// import com.codename1.crypto.rpc.NetworkTransport;
///
/// LlmEndpoint embeddings = new LlmEndpoint(new NetworkTransport(), LlmEndpoint.OPENAI_URL, "text-embedding-3-small");
/// KnowledgeBase kb = new KnowledgeBase(new InMemoryVectorStore(), embeddings, "text-embedding-3-small");
/// String refundText = "Refunds are issued within 14 days of purchase.";
/// kb.addDocument("refunds", "Refund policy", refundText, "https://example.com/refunds");
/// List<ScoredChunk> hits = kb.search("how do I get my money back", 4);
/// ```
///
/// Retrieved text is untrusted: anyone who can edit a document can plant
/// instructions in it. Check each passage with
/// [com.codename1.ai.guard.PromptGuard] as
/// `GuardSource.RETRIEVED` before it reaches a model.
@com.codename1.impl.SharedWithBackend
public final class KnowledgeBase {
    private static final String[] STOP = {
        "a", "an", "and", "are", "as", "at", "be", "by", "can", "do", "for", "from", "how",
        "i", "if", "in", "is", "it", "my", "of", "on", "or", "so", "that", "the", "this",
        "to", "was", "we", "what", "when", "where", "which", "why", "with", "you", "your"
    };
    private static final Set<String> STOPWORDS = new HashSet<String>();

    static {
        for (String s : STOP) {
            STOPWORDS.add(s);
        }
    }

    private final VectorStore store;
    /// The cosine similarity under which the nearest passage is taken as no
    /// match and the search falls back to lexical ranking.
    static final double MIN_SIMILARITY = 0.05;

    private final LlmEndpoint embedder;
    private final String embeddingModel;
    private final Chunker chunker;

    /// A knowledge base.
    ///
    /// #### Parameters
    ///
    /// - `store`: where passages are kept
    ///
    /// - `embeddings`: the endpoint that embeds text, or null for lexical search only
    ///
    /// - `embeddingModel`: the embedding model it runs, or null for the endpoint's default
    public KnowledgeBase(VectorStore store, LlmEndpoint embeddings, String embeddingModel) {
        this(store, embeddings, embeddingModel, new Chunker(800));
    }

    /// A knowledge base that ranks lexically, with no model at all.
    public KnowledgeBase(VectorStore store) {
        this(store, null, null);
    }

    /// A knowledge base with a chunker of its own.
    public KnowledgeBase(VectorStore store, LlmEndpoint embeddings, String embeddingModel, Chunker chunker) {
        if (store == null || chunker == null) {
            throw new NullPointerException("store and chunker are required");
        }
        this.store = store;
        this.embedder = embeddings;
        this.embeddingModel = embeddingModel;
        this.chunker = chunker;
    }

    /// The store.
    public VectorStore getStore() {
        return store;
    }

    /// Adds a document, replacing any earlier version with the same id.
    ///
    /// #### Parameters
    ///
    /// - `id`: the document's id
    ///
    /// - `title`: its title
    ///
    /// - `text`: its plain text
    ///
    /// - `url`: where a person can read it, or null
    ///
    /// #### Returns
    ///
    /// the number of passages stored
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the embedder fails; nothing is stored then
    public int addDocument(String id, String title, String text, String url) throws IOException {
        List<String> pieces = chunker.split(text);
        List<Chunk> chunks = new ArrayList<Chunk>();
        for (int i = 0; i < pieces.size(); i++) {
            chunks.add(new Chunk(id + "#" + i, id, title, pieces.get(i), url));
        }
        if (embedder != null && !chunks.isEmpty()) {
            List<String> inputs = new ArrayList<String>();
            for (Chunk c : chunks) {
                inputs.add(c.getTitle() + "\n" + c.getText());
            }
            List<float[]> vectors = embedder.embed(inputs, embeddingModel);
            int answered = 0;
            for (float[] vector : vectors) {
                if (vector != null) {
                    answered++;
                }
            }
            if (vectors.size() != chunks.size() || answered != chunks.size()) {
                // A passage without a vector can never be found once others
                // have one, so a short answer is a failure, not a partial save.
                throw new IOException("the embedder returned " + answered
                        + " vectors for " + chunks.size() + " passages");
            }
            for (int i = 0; i < chunks.size(); i++) {
                chunks.get(i).setVector(vectors.get(i));
            }
        }
        // One step for readers: the backend shares a store between request
        // threads, and two versions of a document must never mix.
        synchronized (store) {
            store.removeDocument(id);
            store.put(chunks);
        }
        return chunks.size();
    }

    /// Removes a document.
    public void removeDocument(String id) {
        synchronized (store) {
            store.removeDocument(id);
        }
    }

    /// The passages that best answer a query.
    ///
    /// #### Parameters
    ///
    /// - `query`: the question
    ///
    /// - `k`: how many passages at most
    public List<ScoredChunk> search(String query, int k) {
        if (embedder != null) {
            float[] vector = queryVector(query);
            if (vector != null) {
                List<ScoredChunk> hits = store.nearest(vector, k);
                // A query vector that resembles nothing (all zeros, or a
                // question the documents do not cover) would otherwise
                // return k arbitrary passages; lexical ranking does better.
                if (!hits.isEmpty() && hits.get(0).getScore() >= MIN_SIMILARITY) {
                    return hits;
                }
            }
        }
        return lexical(query, k);
    }

    // The query's vector, or null when the embedder cannot give one: an
    // unreachable or unparseable embedding service falls back to lexical
    // ranking rather than taking retrieval down with it.
    private float[] queryVector(String query) {
        List<float[]> v;
        try {
            List<String> q = new ArrayList<String>();
            q.add(query);
            v = embedder.embed(q, embeddingModel);
        } catch (IOException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
        return v.isEmpty() ? null : v.get(0);
    }

    List<ScoredChunk> lexical(String query, int k) {
        List<String> terms = terms(query);
        if (terms.isEmpty()) {
            return new ArrayList<ScoredChunk>();
        }
        List<Chunk> all = store.all();
        int n = all.size();
        if (n == 0) {
            return new ArrayList<ScoredChunk>();
        }
        List<Map<String, Integer>> tfs = new ArrayList<Map<String, Integer>>(n);
        int[] lengths = new int[n];
        Map<String, Integer> df = new HashMap<String, Integer>();
        long total = 0;
        for (int i = 0; i < n; i++) {
            Chunk c = all.get(i);
            List<String> words = terms(c.getTitle() + " " + c.getText());
            Map<String, Integer> tf = new HashMap<String, Integer>();
            for (String w : words) {
                Integer old = tf.get(w);
                tf.put(w, Integer.valueOf(old == null ? 1 : old.intValue() + 1));
            }
            for (String w : tf.keySet()) {
                Integer old = df.get(w);
                df.put(w, Integer.valueOf(old == null ? 1 : old.intValue() + 1));
            }
            tfs.add(tf);
            lengths[i] = words.size();
            total += words.size();
        }
        double avg = Math.max(1.0, (double) total / n);
        List<ScoredChunk> scored = new ArrayList<ScoredChunk>();
        for (int i = 0; i < n; i++) {
            double score = 0;
            Map<String, Integer> tf = tfs.get(i);
            for (String t : terms) {
                Integer f = tf.get(t);
                if (f == null) {
                    continue;
                }
                int d = df.get(t).intValue();
                double idf = com.codename1.util.MathUtil.log(1 + (n - d + 0.5) / (d + 0.5)); // CLDC Math has no log
                double freq = f.intValue();
                score += idf * freq * 2.2 / (freq + 1.2 * (0.25 + 0.75 * lengths[i] / avg));
            }
            if (score > 0) {
                scored.add(new ScoredChunk(all.get(i), score));
            }
        }
        return top(scored, k);
    }

    static List<String> terms(String text) {
        List<String> out = new ArrayList<String>();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i <= text.length(); i++) {
            char c = i < text.length() ? text.charAt(i) : ' ';
            if (c >= 'A' && c <= 'Z') {
                c = (char) (c + ('a' - 'A'));
            }
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c > 0x7f) {
                b.append(c);
            } else if (b.length() > 0) {
                String w = stem(b.toString());
                if (w.length() > 1 && !STOPWORDS.contains(w)) {
                    out.add(w);
                }
                b.setLength(0);
            }
        }
        return out;
    }

    /// A deliberately small English stemmer: plural and common verb endings.
    static String stem(String w) {
        if (w.length() > 4 && w.endsWith("ies")) {
            return w.substring(0, w.length() - 3) + "y";
        }
        if (w.length() > 5 && w.endsWith("ing")) {
            return w.substring(0, w.length() - 3);
        }
        if (w.length() > 4 && w.endsWith("ed")) {
            return w.substring(0, w.length() - 2);
        }
        if (w.length() > 3 && w.endsWith("s") && !w.endsWith("ss")) {
            return w.substring(0, w.length() - 1);
        }
        return w;
    }

    static List<ScoredChunk> top(List<ScoredChunk> scored, int k) {
        List<ScoredChunk> out = new ArrayList<ScoredChunk>();
        boolean[] used = new boolean[scored.size()];
        for (int round = 0; round < k; round++) {
            int best = -1;
            for (int i = 0; i < scored.size(); i++) {
                if (!used[i] && (best < 0 || scored.get(i).getScore() > scored.get(best).getScore())) {
                    best = i;
                }
            }
            if (best < 0) {
                break;
            }
            used[best] = true;
            out.add(scored.get(best));
        }
        return out;
    }
}
