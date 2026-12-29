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
package com.codenameone.developerguide.snippets;

import com.codename1.search.SearchDocument;
import com.codename1.search.SearchHit;
import com.codename1.search.SearchIndex;

import java.io.IOException;
import java.util.List;

/** The on-device search chapter's examples, compiled so they cannot drift. */
public final class DeviceSearchSnippets {
    private DeviceSearchSnippets() {
    }

    public static void index(SearchIndex index) {
        // tag::device-search-index[]
        index.put(new SearchDocument("trip-7", "Lisbon in May")
                .add(SearchDocument.FIELD_HEADING, "h1", "Where to stay")
                .add(SearchDocument.FIELD_BODY, "p1", "The guest house near the river has two rooms"));

        for (SearchHit hit : index.search("\"guest house\" riv", 20)) {
            String line = hit.getTitle() + ": " + hit.getMarkedSnippet("[", "]");
            // Lisbon in May: The [guest] [house] near the [river] has two rooms
        }
        index.remove("trip-7");
        // end::device-search-index[]
    }

    public static SearchIndex open() throws IOException {
        // tag::device-search-save[]
        byte[] key = SearchIndex.deviceKey("search-key");
        SearchIndex index = key == null ? new SearchIndex() : SearchIndex.load("search-index", key);
        // ... put and remove documents ...
        if (key != null) {
            index.save("search-index", key);
        }
        // end::device-search-save[]
        return index;
    }

    /** Computes one vector for a text with the application's embedding model. */
    public interface Embedder {
        float[] embed(String text);
    }

    public static List<SearchHit> hybrid(SearchIndex index, Embedder model, String query) {
        // tag::device-search-hybrid[]
        List<SearchDocument.Passage> passages = index.getIndexedPassages("trip-7");
        float[][] vectors = new float[passages.size()][];
        for (int i = 0; i < vectors.length; i++) {
            vectors[i] = model.embed(passages.get(i).getText());
        }
        index.setVectors("trip-7", vectors);

        List<SearchHit> hits = index.search(query, model.embed(query), 0.5, 20);
        // end::device-search-hybrid[]
        return hits;
    }
}
