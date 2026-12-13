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
package com.codename1.spreadsheet;

/// One entry of a cell's comment thread: the first entry is the comment, the rest are replies
/// to it. Entries are immutable; a thread is replaced as a whole with
/// {@link Sheet#setThreadedComments(int, int, java.util.List)}.
public final class ThreadedComment {
    /// The entry's identifier, unique within the workbook.
    public final String id;
    /// The identifier of the entry this replies to, or null for the first entry of a thread.
    public final String parentId;
    /// Who wrote it, or an empty string when not known.
    public final String author;
    /// When it was written, as an ISO-8601 string, or an empty string when not known.
    public final String date;
    /// The text of the entry.
    public final String text;
    /// Whether the thread is marked resolved; meaningful on the first entry only.
    public final boolean resolved;

    /// Creates an entry.
    ///
    /// #### Parameters
    ///
    /// - `id`: the entry's identifier
    /// - `parentId`: the identifier of the entry replied to, or null for the first entry
    /// - `author`: the author, or null for none
    /// - `date`: an ISO-8601 date, or null for none
    /// - `text`: the text, or null for none
    /// - `resolved`: whether the thread is resolved, set on the first entry
    public ThreadedComment(String id, String parentId, String author, String date, String text,
            boolean resolved) {
        this.id = id;
        this.parentId = parentId;
        this.author = author == null ? "" : author;
        this.date = date == null ? "" : date;
        this.text = text == null ? "" : text;
        this.resolved = resolved;
    }
}
