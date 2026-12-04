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

/// One result of [SearchIndex#search(String, int)]: the document, the passage that matched
/// best, and a snippet of it with the matched words marked.
public final class SearchHit {
    private final String documentId;
    private final String title;
    private final String location;
    private final String field;
    private final String text;
    private final String snippet;
    private final int[] highlights;
    private final double score;
    private final boolean confidential;

    SearchHit(String documentId, String title, String location, String field, String text,
              String snippet, int[] highlights, double score, boolean confidential) {
        this.documentId = documentId;
        this.title = title;
        this.location = location;
        this.field = field;
        this.text = text;
        this.snippet = snippet;
        this.highlights = highlights;
        this.score = score;
        this.confidential = confidential;
    }

    /// The document id.
    ///
    /// #### Returns
    ///
    /// the id the document was indexed under
    public String getDocumentId() {
        return documentId;
    }

    /// The document title.
    ///
    /// #### Returns
    ///
    /// the title
    public String getTitle() {
        return title;
    }

    /// Where the best passage is.
    ///
    /// #### Returns
    ///
    /// the passage location
    public String getLocation() {
        return location;
    }

    /// The field of the best passage.
    ///
    /// #### Returns
    ///
    /// the field
    public String getField() {
        return field;
    }

    /// The whole text of the best passage.
    ///
    /// #### Returns
    ///
    /// the passage text
    public String getText() {
        return text;
    }

    /// A short extract of the passage around the first match.
    ///
    /// #### Returns
    ///
    /// the snippet
    public String getSnippet() {
        return snippet;
    }

    /// The matched ranges of the snippet, as start and end offset pairs.
    ///
    /// #### Returns
    ///
    /// a copy of the ranges
    public int[] getHighlights() {
        int[] out = new int[highlights.length];
        System.arraycopy(highlights, 0, out, 0, out.length);
        return out;
    }

    /// The snippet with every match wrapped in the given marks.
    ///
    /// #### Parameters
    ///
    /// - `open`: text placed before a match
    /// - `close`: text placed after it
    ///
    /// #### Returns
    ///
    /// the marked snippet
    public String getMarkedSnippet(String open, String close) {
        StringBuilder sb = new StringBuilder();
        int at = 0;
        for (int i = 0; i + 1 < highlights.length; i += 2) {
            sb.append(snippet.substring(at, highlights[i])).append(open)
                    .append(snippet.substring(highlights[i], highlights[i + 1])).append(close);
            at = highlights[i + 1];
        }
        sb.append(snippet.substring(at));
        return sb.toString();
    }

    /// The relevance; only comparable within one search.
    ///
    /// #### Returns
    ///
    /// the score
    public double getScore() {
        return score;
    }

    /// Whether the document was marked as never leaving the device.
    ///
    /// #### Returns
    ///
    /// the flag of [SearchDocument#setConfidential(boolean)]
    public boolean isConfidential() {
        return confidential;
    }
}
