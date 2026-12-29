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

import java.util.ArrayList;
import java.util.List;

/// A document as a [SearchIndex] sees it: an id, a title and the passages its text was split
/// into. Each passage carries the field it came from, which weighs its matches, and a location
/// that tells the application where to jump when the hit is opened.
public final class SearchDocument {
    /// Body text.
    public static final String FIELD_BODY = "body";
    /// The document's title.
    public static final String FIELD_TITLE = "title";
    /// A heading.
    public static final String FIELD_HEADING = "heading";
    /// A comment or a note.
    public static final String FIELD_COMMENT = "comment";
    /// A spreadsheet cell value.
    public static final String FIELD_CELL = "cell";
    /// A sheet or table name.
    public static final String FIELD_NAME = "name";
    /// A slide title.
    public static final String FIELD_SLIDE_TITLE = "slideTitle";

    /// One passage of a document.
    public static final class Passage {
        private final String field;
        private final String location;
        private final String text;

        /// Creates a passage.
        ///
        /// #### Parameters
        ///
        /// - `field`: the field, one of the `FIELD_` constants or the application's own
        /// - `location`: where the passage is, in terms the application understands
        /// - `text`: the text
        public Passage(String field, String location, String text) {
            this.field = field == null ? FIELD_BODY : field;
            this.location = location == null ? "" : location;
            this.text = text == null ? "" : text;
        }

        /// The field.
        ///
        /// #### Returns
        ///
        /// the field name
        public String getField() {
            return field;
        }

        /// The location.
        ///
        /// #### Returns
        ///
        /// the location, never null
        public String getLocation() {
            return location;
        }

        /// The text.
        ///
        /// #### Returns
        ///
        /// the text, never null
        public String getText() {
            return text;
        }
    }

    private final String id;
    private final String title;
    private final List<Passage> passages = new ArrayList<Passage>();
    private boolean confidential;

    /// Creates a document with no passages. The title is indexed as a passage of its own.
    ///
    /// #### Parameters
    ///
    /// - `id`: a stable id; indexing a document with the id of an indexed one replaces it
    /// - `title`: the title shown in results
    public SearchDocument(String id, String title) {
        this.id = id;
        this.title = title == null ? "" : title;
    }

    /// Adds a passage; empty text is skipped.
    ///
    /// #### Parameters
    ///
    /// - `field`: the field
    /// - `location`: where it is
    /// - `text`: the text
    ///
    /// #### Returns
    ///
    /// this document
    public SearchDocument add(String field, String location, String text) {
        if (text != null && text.length() > 0) {
            passages.add(new Passage(field, location, text));
        }
        return this;
    }

    /// The id.
    ///
    /// #### Returns
    ///
    /// the id
    public String getId() {
        return id;
    }

    /// The title.
    ///
    /// #### Returns
    ///
    /// the title, never null
    public String getTitle() {
        return title;
    }

    /// A copy the caller's later changes do not reach. Passages themselves never change.
    SearchDocument copy() {
        SearchDocument d = new SearchDocument(id, title);
        d.confidential = confidential;
        d.passages.addAll(passages);
        return d;
    }

    /// The passages, in order.
    ///
    /// #### Returns
    ///
    /// a copy of the list
    public List<Passage> getPassages() {
        return new ArrayList<Passage>(passages);
    }

    /// Marks the document as one whose text must never leave the device, such as an end to end
    /// encrypted file; [SearchIndex] keeps the flag so a caller deciding where to send passages
    /// can honour it.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to mark it
    public void setConfidential(boolean value) {
        confidential = value;
    }

    /// Whether the document must never leave the device.
    ///
    /// #### Returns
    ///
    /// the flag
    public boolean isConfidential() {
        return confidential;
    }
}
