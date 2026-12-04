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
package com.codenameone.office.search;

import com.codename1.io.Log;
import com.codename1.search.SearchHit;
import com.codename1.search.SearchIndex;
import com.codenameone.office.model.OfficeFile;

import java.io.IOException;
import java.util.List;

/// The application's private search over the files saved on this device. The index lives in
/// [SearchIndex], sealed under a device key; it is updated for one file at every save and
/// never leaves the device. "Ask your documents" retrieves the best passages and hands them
/// to a model: the local one, or a cloud one only when the AI settings allow cloud and no
/// passage comes from a confidential file.
public final class LocalSearch {
    static final String STORAGE = "office-search.idx";
    static final String KEY_ACCOUNT = "office.search.key";
    private static final LocalSearch INSTANCE = new LocalSearch();

    /// Turns text into an embedding vector; supplied when a local embedding model is set up.
    public interface Embedder {
        /// Embeds a text.
        ///
        /// #### Parameters
        ///
        /// - `text`: the text
        ///
        /// #### Returns
        ///
        /// the vector, or null when the model cannot embed it
        float[] embed(String text);
    }

    /// A model answering a prompt.
    public interface Model {
        /// Answers a prompt and reports the answer, or null on failure, to the callback.
        ///
        /// #### Parameters
        ///
        /// - `prompt`: the prompt
        /// - `answer`: receives the answer
        void complete(String prompt, Answer answer);
    }

    /// Receives an answer.
    public interface Answer {
        /// Called with the answer.
        ///
        /// #### Parameters
        ///
        /// - `text`: the answer, or a reason no model could answer
        /// - `passages`: the passages the answer was based on
        void done(String text, List<SearchHit> passages);
    }

    private SearchIndex index;
    private byte[] key;
    private boolean opened;
    private Embedder embedder;
    private Model localModel;
    private Model cloudModel;
    private boolean cloudAllowed;

    LocalSearch() {
    }

    /// The application's search.
    ///
    /// #### Returns
    ///
    /// the instance
    public static LocalSearch get() {
        return INSTANCE;
    }

    /// Uses a given index and key instead of the stored ones; for tests.
    ///
    /// #### Parameters
    ///
    /// - `ix`: the index
    /// - `sealKey`: the key, or null to keep it in memory only
    void use(SearchIndex ix, byte[] sealKey) {
        index = ix;
        key = sealKey;
        opened = true;
    }

    private SearchIndex index() {
        if (!opened) {
            opened = true;
            key = SearchIndex.deviceKey(KEY_ACCOUNT);
            // with no secure storage there is no key, and the index is kept in memory only
            index = key == null ? new SearchIndex() : SearchIndex.load(STORAGE, key);
        }
        return index;
    }

    /// Sets the embedding model, or null for lexical ranking only.
    ///
    /// #### Parameters
    ///
    /// - `e`: the embedder
    public void setEmbedder(Embedder e) {
        embedder = e;
    }

    /// Sets the models "ask your documents" may use.
    ///
    /// #### Parameters
    ///
    /// - `local`: the on-device model, or null
    /// - `cloud`: a cloud model, or null
    /// - `allowCloud`: whether the AI settings allow sending text to the cloud model
    public void setModels(Model local, Model cloud, boolean allowCloud) {
        localModel = local;
        cloudModel = cloud;
        cloudAllowed = allowCloud;
    }

    /// Re-indexes one saved file.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file id
    /// - `file`: the file as saved
    public void update(String id, OfficeFile file) {
        update(id, file, false);
    }

    /// Re-indexes one saved file, flagging it confidential when it is end-to-end
    /// encrypted: its passages then never go to a cloud model.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file id
    /// - `file`: the file as saved
    /// - `confidential`: true for an end-to-end encrypted document
    public void update(String id, OfficeFile file, boolean confidential) {
        if (id == null) {
            return;
        }
        SearchIndex ix = index();
        try {
            com.codename1.search.SearchDocument d = DocumentText.extract(id, file);
            if (confidential) {
                d.setConfidential(true);
            }
            ix.put(d);
            if (embedder != null) {
                List<com.codename1.search.SearchDocument.Passage> ps = ix.getIndexedPassages(id);
                float[][] v = new float[ps.size()][];
                boolean all = true;
                for (int i = 0; i < v.length && all; i++) {
                    v[i] = embedder.embed(ps.get(i).getText());
                    all = v[i] != null && v[i].length > 0;
                }
                // a model that cannot embed leaves the file keyword searchable only
                if (all) {
                    ix.setVectors(id, v);
                }
            }
        } catch (IOException ex) {
            // a file that cannot be read is dropped rather than left with stale text
            ix.remove(id);
        }
        persist();
    }

    /// The embedding of `text`, or null when there is no embedder or it gave none.
    private float[] vector(String text) {
        float[] v = embedder == null ? null : embedder.embed(text);
        return v == null || v.length == 0 ? null : v;
    }

    /// Drops a file from the index, after it was deleted.
    ///
    /// #### Parameters
    ///
    /// - `id`: the file id
    public void remove(String id) {
        if (index().remove(id)) {
            persist();
        }
    }

    private void persist() {
        if (key == null) {
            return;
        }
        try {
            index.save(STORAGE, key);
        } catch (IOException ex) {
            Log.e(ex);
        }
    }

    /// Searches the files.
    ///
    /// #### Parameters
    ///
    /// - `query`: the query
    /// - `max`: the most files
    ///
    /// #### Returns
    ///
    /// one hit per file, best first
    public List<SearchHit> search(String query, int max) {
        float[] qv = vector(query);
        return index().search(query, qv, qv == null ? 0 : 0.35, max);
    }

    /// Answers a question from the indexed files.
    ///
    /// #### Parameters
    ///
    /// - `question`: the question
    /// - `answer`: receives the answer
    public void ask(String question, final Answer answer) {
        float[] qv = vector(question);
        final List<SearchHit> passages = index().searchPassages(question, qv, qv == null ? 0 : 0.35, 6);
        if (passages.isEmpty()) {
            answer.done("Nothing in your files matches the question.", passages);
            return;
        }
        Model m = chooseModel(passages);
        if (m == null) {
            answer.done("Set up an on-device model in the AI settings to ask your files.", passages);
            return;
        }
        m.complete(prompt(question, passages), (text, ignored) -> answer.done(text, passages));
    }

    /// The model passages may go to: the local one always; the cloud one only when allowed and
    /// no passage is confidential.
    Model chooseModel(List<SearchHit> passages) {
        if (localModel != null) {
            return localModel;
        }
        if (cloudModel == null || !cloudAllowed) {
            return null;
        }
        for (SearchHit h : passages) {
            if (h.isConfidential()) {
                return null;
            }
        }
        return cloudModel;
    }

    static String prompt(String question, List<SearchHit> passages) {
        StringBuilder sb = new StringBuilder("Answer the question using only these passages from the "
                + "person's files. Name the file for each fact. If they do not answer it, say so.\n\n");
        for (int i = 0; i < passages.size(); i++) {
            SearchHit h = passages.get(i);
            sb.append('[').append(i + 1).append("] ").append(h.getTitle());
            if (h.getLocation().length() > 0) {
                sb.append(" (").append(h.getLocation()).append(')');
            }
            sb.append(":\n").append(h.getText()).append("\n\n");
        }
        return sb.append("Question: ").append(question).toString();
    }
}
