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
import com.codename1.search.SearchDocument;
import com.codename1.search.SearchHit;
import com.codename1.search.SearchIndex;
import com.codename1.ui.CN;
import com.codenameone.office.model.OfficeFile;

import java.io.IOException;
import java.util.ArrayList;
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

    /// Fetches the device key the index is sealed with. It may block on the platform's
    /// secure storage (the macOS keychain shows a prompt), so it is only ever called on a
    /// background thread.
    interface KeySource {
        /// The key, or null when the platform has no secure storage.
        ///
        /// #### Returns
        ///
        /// the key
        byte[] fetch();
    }

    private static final int KEY_NONE = 0;
    private static final int KEY_FETCHING = 1;
    private static final int KEY_READY = 2;

    private SearchIndex index;
    private byte[] key;
    // all of the state below is touched on the EDT only; the key thread hands its result
    // back with callSerially
    private int keyState = KEY_NONE;
    private KeySource keySource = () -> SearchIndex.deviceKey(KEY_ACCOUNT);
    /// Index changes made before the key arrived: a [SearchDocument] to put, or a String id
    /// to remove, in order.
    private final List<Object> pending = new ArrayList<Object>();
    private final List<Boolean> pendingConfidential = new ArrayList<Boolean>();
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
        keyState = KEY_READY;
        pending.clear();
        pendingConfidential.clear();
    }

    /// Replaces where the key comes from; for tests.
    ///
    /// #### Parameters
    ///
    /// - `source`: the key source
    void setKeySource(KeySource source) {
        keySource = source;
    }

    /// Starts fetching the device key off the EDT, if that has not started yet. Called at
    /// startup so the first save finds the index open; every other entry point calls it too.
    public void warmUp() {
        if (keyState != KEY_NONE) {
            return;
        }
        keyState = KEY_FETCHING;
        final KeySource source = keySource;
        CN.startThread(() -> {
            byte[] k = null;
            try {
                k = source.fetch();
            } catch (RuntimeException ex) {
                Log.e(ex);
            }
            final byte[] fetched = k;
            CN.callSerially(() -> keyArrived(fetched));
        }, "office-search-key").start();
    }

    private void keyArrived(byte[] k) {
        if (keyState == KEY_READY) {
            // use() replaced the index meanwhile
            return;
        }
        key = k;
        // with no secure storage there is no key, and the index is kept in memory only
        index = k == null ? new SearchIndex() : SearchIndex.load(STORAGE, k);
        keyState = KEY_READY;
        if (pending.isEmpty()) {
            return;
        }
        for (int i = 0; i < pending.size(); i++) {
            Object op = pending.get(i);
            if (op instanceof SearchDocument) {
                apply((SearchDocument) op, pendingConfidential.get(i).booleanValue());
            } else if (op instanceof String) {
                index.remove((String) op);
            }
        }
        pending.clear();
        pendingConfidential.clear();
        persist();
    }

    /// The open index, or null while the key is still being fetched.
    private SearchIndex index() {
        if (keyState != KEY_READY) {
            warmUp();
            return null;
        }
        return index;
    }

    private void queue(Object op, boolean confidential) {
        pending.add(op);
        pendingConfidential.add(Boolean.valueOf(confidential));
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
        SearchDocument d;
        try {
            // a document in privacy mode is not searchable: a passage in a result is its
            // content, shown without the confirmation the document asks for
            d = file.isConfirmIdentity() ? null : DocumentText.extract(id, file);
        } catch (IOException ex) {
            d = null;
        }
        SearchIndex ix = index();
        if (ix == null) {
            // the key is still on its way (the keychain may be asking the person): the save
            // never waits for it, the change is applied when it arrives
            queue(d == null ? (Object) id : d, confidential);
            return;
        }
        if (d == null) {
            // a file that cannot be read is dropped rather than left with stale text
            ix.remove(id);
        } else {
            apply(d, confidential);
        }
        persist();
    }

    private void apply(SearchDocument d, boolean confidential) {
        SearchIndex ix = index;
        String id = d.getId();
        if (confidential) {
            d.setConfidential(true);
        }
        ix.put(d);
        if (embedder != null) {
            List<SearchDocument.Passage> ps = ix.getIndexedPassages(id);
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
        SearchIndex ix = index();
        if (ix == null) {
            queue(id, false);
        } else if (ix.remove(id)) {
            persist();
        }
    }

    private void persist() {
        if (key == null || index == null) {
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
        SearchIndex ix = index();
        if (ix == null) {
            // the index opens once the key arrives; until then nothing is found
            return new ArrayList<SearchHit>();
        }
        float[] qv = vector(query);
        return ix.search(query, qv, qv == null ? 0 : 0.35, max);
    }

    /// Answers a question from the indexed files.
    ///
    /// #### Parameters
    ///
    /// - `question`: the question
    /// - `answer`: receives the answer
    public void ask(String question, final Answer answer) {
        SearchIndex ix = index();
        if (ix == null) {
            answer.done("Your files are still being opened for search. Try again in a moment.",
                    new ArrayList<SearchHit>());
            return;
        }
        float[] qv = vector(question);
        final List<SearchHit> passages = ix.searchPassages(question, qv, qv == null ? 0 : 0.35, 6);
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
