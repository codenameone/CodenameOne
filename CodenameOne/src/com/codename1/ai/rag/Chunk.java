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

/// A passage of a knowledge-base document, the unit retrieval returns.
@com.codename1.impl.SharedWithBackend
public final class Chunk {
    private final String id;
    private final String documentId;
    private final String title;
    private final String text;
    private final String url;
    private float[] vector;

    /// A passage.
    ///
    /// #### Parameters
    ///
    /// - `id`: unique within the store
    ///
    /// - `documentId`: the document it was cut from
    ///
    /// - `title`: the document's title, shown as a source
    ///
    /// - `text`: the passage
    ///
    /// - `url`: where the document can be read, or null
    public Chunk(String id, String documentId, String title, String text, String url) {
        this.id = id;
        this.documentId = documentId;
        this.title = title == null ? "" : title;
        this.text = text == null ? "" : text;
        this.url = url;
    }

    /// Its id.
    public String getId() {
        return id;
    }

    /// The document it belongs to.
    public String getDocumentId() {
        return documentId;
    }

    /// The document's title.
    public String getTitle() {
        return title;
    }

    /// The passage.
    public String getText() {
        return text;
    }

    /// The document's URL, or null.
    public String getUrl() {
        return url;
    }

    /// Its embedding, or null when the store has no embedder.
    public float[] getVector() {
        return vector;
    }

    /// Sets its embedding.
    public void setVector(float[] vector) {
        this.vector = vector;
    }
}
