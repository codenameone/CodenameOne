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

import com.codename1.io.Log;
import com.codename1.search.SearchDocument;
import com.codename1.search.SearchHit;
import com.codename1.search.SearchIndex;

import java.io.IOException;
import java.util.List;

/** The on-device search chapter's examples, compiled so they cannot drift. */
public final class DeviceSearchSnippets {
    private DeviceSearchSnippets() {
    }

    public static void index() {
        // tag::device-search-index[]
        SearchIndex index = new SearchIndex();
        index.put(new SearchDocument("trip-7", "Lisbon in May")
                .add(SearchDocument.FIELD_HEADING, "h1", "Where to stay")
                .add(SearchDocument.FIELD_BODY, "p1", "The guest house near the river has two rooms"));

        for (SearchHit hit : index.search("\"guest house\" riv", 20)) {
            Log.p(hit.getTitle() + ": " + hit.getMarkedSnippet("[", "]"));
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

    public static List<SearchHit> hybrid() {
        // tag::device-search-hybrid[]
        SearchIndex index = new SearchIndex();
        index.put(new SearchDocument("trip-7", "Lisbon in May")
                .add(SearchDocument.FIELD_BODY, "p1", "The guest house has two rooms"));

        // One vector for each of index.getIndexedPassages("trip-7"), in that order.
        // Take them from your embedding model; these are made up.
        index.setVectors("trip-7", new float[][] {{0.2f, 0.9f}, {0.8f, 0.6f}});

        float[] query = {0.7f, 0.7f};        // the same model's vector for the query
        List<SearchHit> hits = index.search("place to sleep", query, 0.5, 20);
        // end::device-search-hybrid[]
        return hits;
    }
}
