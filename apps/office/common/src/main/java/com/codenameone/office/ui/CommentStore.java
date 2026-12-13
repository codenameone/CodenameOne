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
package com.codenameone.office.ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// An editor's side of the shared comments: every editor's comment model seen as the same
/// threads, so [CommentsPane], the in-canvas markers and the comment commands look and work
/// identically in Docs, Sheets, Slides and Draw. A thread is anchored to whatever the editor
/// comments on (a text range, a cell, a slide or one of its elements, a drawing node); the
/// store names it with a short label and can move the view to it.
public interface CommentStore {

    /// One comment of a thread: the first one opens it, the rest are replies.
    final class Entry {
        /// The comment's id in the editor's model.
        public final String id;
        /// Who wrote it, "" when unknown.
        public final String author;
        /// When it was written, as the file stores it, "" when unknown.
        public final String date;
        /// What it says.
        public final String text;

        /// Creates an entry.
        ///
        /// #### Parameters
        ///
        /// - `id`: the id
        /// - `author`: the author
        /// - `date`: the date
        /// - `text`: the text
        public Entry(String id, String author, String date, String text) {
            this.id = id;
            this.author = author == null ? "" : author;
            this.date = date == null ? "" : date;
            this.text = text == null ? "" : text;
        }
    }

    /// A conversation anchored at one place.
    final class Thread {
        /// The id of the thread's first comment.
        public final String id;
        /// Where it is, for people: "B4", "Slide 3", "Page 2", a quote of the text.
        public final String anchor;
        /// Whether it is resolved.
        public final boolean resolved;
        /// The comments, the first one first.
        public final List<Entry> entries;

        /// Creates a thread.
        ///
        /// #### Parameters
        ///
        /// - `id`: the first comment's id
        /// - `anchor`: the label of where it is
        /// - `resolved`: whether it is resolved
        /// - `entries`: the comments, never empty
        public Thread(String id, String anchor, boolean resolved, List<Entry> entries) {
            this.id = id;
            this.anchor = anchor == null ? "" : anchor;
            this.resolved = resolved;
            this.entries = Collections.unmodifiableList(new ArrayList<Entry>(entries));
        }

        /// The first comment.
        ///
        /// #### Returns
        ///
        /// the entry that opened the thread
        public Entry first() {
            return entries.get(0);
        }
    }

    /// Every thread, in document order.
    ///
    /// #### Returns
    ///
    /// the threads
    List<Thread> threads();

    /// Where a new comment would go now, or null when nothing there can take one.
    ///
    /// #### Returns
    ///
    /// the label of the selection, or null
    String target();

    /// The thread at the caret or selection, or null.
    ///
    /// #### Returns
    ///
    /// the thread's id, or null
    String current();

    /// Comments the selection.
    ///
    /// #### Parameters
    ///
    /// - `text`: the comment
    ///
    /// #### Returns
    ///
    /// the new thread's id, or null when nothing is selected that can take one
    String add(String text);

    /// Replies in a thread.
    ///
    /// #### Parameters
    ///
    /// - `threadId`: the thread
    /// - `text`: the reply
    ///
    /// #### Returns
    ///
    /// true when it was added
    boolean reply(String threadId, String text);

    /// Resolves or reopens a thread.
    ///
    /// #### Parameters
    ///
    /// - `threadId`: the thread
    /// - `resolved`: true to resolve, false to reopen
    ///
    /// #### Returns
    ///
    /// true when it changed
    boolean setResolved(String threadId, boolean resolved);

    /// Deletes a whole thread.
    ///
    /// #### Parameters
    ///
    /// - `threadId`: the thread
    ///
    /// #### Returns
    ///
    /// true when it was deleted
    boolean delete(String threadId);

    /// Moves the view to a thread's anchor and selects it.
    ///
    /// #### Parameters
    ///
    /// - `threadId`: the thread
    void reveal(String threadId);

    /// Asks to hear of every change to the comments, made here or by someone else.
    ///
    /// #### Parameters
    ///
    /// - `r`: called after a change
    void addChangeListener(Runnable r);

    /// Where a thread's marker is drawn on the canvas: the top right corner of its anchor in
    /// absolute pixels, or null when the anchor is not in view (another sheet or slide, or
    /// nothing on the canvas to point at).
    ///
    /// #### Parameters
    ///
    /// - `threadId`: the thread
    ///
    /// #### Returns
    ///
    /// `{x, y}`, or null
    default int[] marker(String threadId) {
        return null;
    }

    /// The side in pixels of a thread's marker when the anchor is too small for the standard
    /// note: a spreadsheet cell shows a corner flag inside its own bounds, as Numbers does, so
    /// the marker never covers the cell's value. 0 means the standard note.
    ///
    /// #### Parameters
    ///
    /// - `threadId`: the thread
    ///
    /// #### Returns
    ///
    /// the flag's side, or 0 for the standard marker
    default int cornerFlag(String threadId) {
        return 0;
    }

    /// A thread by id.
    ///
    /// #### Parameters
    ///
    /// - `store`: the store
    /// - `id`: the thread's id
    ///
    /// #### Returns
    ///
    /// the thread, or null
    static Thread find(CommentStore store, String id) {
        if (id == null) {
            return null;
        }
        for (Thread t : store.threads()) {
            if (id.equals(t.id)) {
                return t;
            }
        }
        return null;
    }
}
