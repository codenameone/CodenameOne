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

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// A [VectorStore] in memory, searched by a flat cosine scan.
@com.codename1.impl.SharedWithBackend
public final class InMemoryVectorStore implements VectorStore {
    private final Map<String, Chunk> chunks = new LinkedHashMap<String, Chunk>();

    @Override
    public synchronized void put(List<Chunk> list) {
        for (Chunk c : list) {
            chunks.put(c.getId(), c);
        }
    }

    @Override
    public synchronized void removeDocument(String documentId) {
        Iterator<Chunk> it = chunks.values().iterator();
        while (it.hasNext()) {
            if (documentId.equals(it.next().getDocumentId())) {
                it.remove();
            }
        }
    }

    @Override
    public synchronized List<Chunk> all() {
        return new ArrayList<Chunk>(chunks.values());
    }

    @Override
    public List<ScoredChunk> nearest(float[] vector, int k) {
        List<ScoredChunk> scored = new ArrayList<ScoredChunk>();
        for (Chunk c : all()) {
            float[] v = c.getVector();
            if (v != null && v.length == vector.length) {
                scored.add(new ScoredChunk(c, cosine(vector, v)));
            }
        }
        return KnowledgeBase.top(scored, k);
    }

    static double cosine(float[] a, float[] b) {
        double dot = 0;
        double na = 0;
        double nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
            na += (double) a[i] * a[i];
            nb += (double) b[i] * b[i];
        }
        if (na == 0 || nb == 0) {
            return 0;
        }
        return dot / Math.sqrt(na * nb);
    }
}
