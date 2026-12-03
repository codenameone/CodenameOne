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
package com.codename1.wordprocessing;

/// A review comment anchored to a range of the document: from an offset in one paragraph to an
/// offset in the same or a later one. Paragraphs are named by id, so the anchor survives edits
/// elsewhere.
public final class Comment {
    /// The comment's id, unique within the document.
    public final String id;

    /// Who wrote it.
    public final String author;

    /// When, as an ISO 8601 date and time, or empty.
    public final String date;

    /// The comment's text; paragraphs are separated by newlines.
    public final String text;

    /// Whether the discussion is marked done.
    public final boolean resolved;

    /// The id of the paragraph the range starts in.
    public final String startId;

    /// The offset in that paragraph.
    public final int start;

    /// The id of the paragraph the range ends in.
    public final String endId;

    /// The offset in that paragraph, exclusive.
    public final int end;

    /// The comment this one replies to, or null for a comment that starts a thread. A reply
    /// carries its parent's anchors.
    public final String parentId;

    /// The id Word keeps for the comment across edits (`w16cid:durableId`, eight hex digits),
    /// or null when it has none yet.
    public final String durableId;

    /// When the comment was made in UTC (`w16cex:dateUtc`), or null when the source did not say.
    public final String dateUtc;

    /// The tracked insertion that added the comment itself, or null. Set when a tracked
    /// insertion holds nothing but the comment (an OpenDocument change region around a lone
    /// `office:annotation`), which no text run can carry: accepting it keeps the comment,
    /// rejecting it removes the comment.
    public final Revision revision;

    // set by the OpenDocument reader on the copy that took an office:annotation-end, so a range
    // that white space collapsing left empty (whitespace.odt) is still written as a range; any
    // other copy starts without it and is written from its anchors alone
    boolean odfRanged;

    /// Creates a comment.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    ///
    /// - `author`: the author, or null
    ///
    /// - `date`: the date, or null
    ///
    /// - `text`: the text, or null
    ///
    /// - `resolved`: whether it is done
    ///
    /// - `startId`: the paragraph the range starts in
    ///
    /// - `start`: the offset there
    ///
    /// - `endId`: the paragraph the range ends in
    ///
    /// - `end`: the offset there, exclusive
    public Comment(String id, String author, String date, String text, boolean resolved,
            String startId, int start, String endId, int end) {
        this(id, author, date, text, resolved, startId, start, endId, end, null);
    }

    /// Creates a comment that may reply to another.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    ///
    /// - `author`: the author, or null
    ///
    /// - `date`: the date, or null
    ///
    /// - `text`: the text, or null
    ///
    /// - `resolved`: whether it is done
    ///
    /// - `startId`: the paragraph the range starts in
    ///
    /// - `start`: the offset there
    ///
    /// - `endId`: the paragraph the range ends in
    ///
    /// - `end`: the offset there, exclusive
    ///
    /// - `parentId`: the comment this replies to, or null
    public Comment(String id, String author, String date, String text, boolean resolved,
            String startId, int start, String endId, int end, String parentId) {
        if (id == null || id.length() == 0 || startId == null || endId == null) {
            throw new IllegalArgumentException("Comment id and anchors are required");
        }
        this.id = id;
        this.author = author == null ? "" : author;
        this.date = date == null ? "" : date;
        this.text = text == null ? "" : text;
        this.resolved = resolved;
        this.startId = startId;
        this.start = Math.max(0, start);
        this.endId = endId;
        this.end = Math.max(0, end);
        this.parentId = parentId == null || parentId.length() == 0 ? null : parentId;
        this.durableId = null;
        this.dateUtc = null;
        this.revision = null;
    }

    private Comment(Comment c, String startId, int start, String endId, int end, boolean resolved,
            String parentId, String durableId, String dateUtc) {
        this(c, startId, start, endId, end, resolved, parentId, durableId, dateUtc, c.revision);
    }

    private Comment(Comment c, String startId, int start, String endId, int end, boolean resolved,
            String parentId, String durableId, String dateUtc, Revision revision) {
        this.id = c.id;
        this.author = c.author;
        this.date = c.date;
        this.text = c.text;
        this.resolved = resolved;
        this.startId = startId;
        this.start = Math.max(0, start);
        this.endId = endId;
        this.end = Math.max(0, end);
        this.parentId = parentId == null || parentId.length() == 0 ? null : parentId;
        this.durableId = empty(durableId) ? null : durableId;
        this.dateUtc = empty(dateUtc) ? null : dateUtc;
        this.revision = revision;
    }

    /// A copy recording the tracked insertion that added the comment.
    ///
    /// #### Parameters
    ///
    /// - `value`: the insertion, or null when the comment is not a tracked change
    ///
    /// #### Returns
    ///
    /// the copy
    public Comment withRevision(Revision value) {
        Comment out = new Comment(this, startId, start, endId, end, resolved, parentId, durableId,
                dateUtc, value);
        out.odfRanged = odfRanged;
        return out;
    }

    private static boolean empty(String s) {
        return s == null || s.length() == 0;
    }

    /// A copy carrying Word's durable id and UTC date, which the comment keeps through edits.
    ///
    /// #### Parameters
    ///
    /// - `newDurableId`: the durable id, or null
    ///
    /// - `newDateUtc`: the UTC date, or null
    ///
    /// #### Returns
    ///
    /// the comment
    public Comment withDurableId(String newDurableId, String newDateUtc) {
        return new Comment(this, startId, start, endId, end, resolved, parentId, newDurableId,
                newDateUtc);
    }

    /// A copy marked resolved or open.
    ///
    /// #### Parameters
    ///
    /// - `value`: whether it is done
    ///
    /// #### Returns
    ///
    /// the comment
    public Comment withResolved(boolean value) {
        return new Comment(this, startId, start, endId, end, value, parentId, durableId, dateUtc);
    }

    /// A copy anchored elsewhere, keeping everything else.
    ///
    /// #### Parameters
    ///
    /// - `newStartId`: the paragraph the range starts in
    ///
    /// - `newStart`: the offset there
    ///
    /// - `newEndId`: the paragraph the range ends in
    ///
    /// - `newEnd`: the offset there, exclusive
    ///
    /// #### Returns
    ///
    /// the comment
    public Comment withAnchors(String newStartId, int newStart, String newEndId, int newEnd) {
        return new Comment(this, newStartId, newStart, newEndId, newEnd, resolved, parentId,
                durableId, dateUtc);
    }

    /// A copy that replies to another comment, or starts a thread.
    ///
    /// #### Parameters
    ///
    /// - `value`: the parent comment's id, or null
    ///
    /// #### Returns
    ///
    /// the comment
    public Comment withParent(String value) {
        return new Comment(this, startId, start, endId, end, resolved, value, durableId, dateUtc);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Comment)) {
            return false;
        }
        Comment c = (Comment) o;
        return id.equals(c.id) && author.equals(c.author) && date.equals(c.date) && text.equals(c.text)
                && resolved == c.resolved && startId.equals(c.startId) && start == c.start
                && endId.equals(c.endId) && end == c.end
                && (parentId == null ? c.parentId == null : parentId.equals(c.parentId))
                && (durableId == null ? c.durableId == null : durableId.equals(c.durableId))
                && (dateUtc == null ? c.dateUtc == null : dateUtc.equals(c.dateUtc))
                && (revision == null ? c.revision == null : revision.equals(c.revision));
    }

    @Override
    public int hashCode() {
        return id.hashCode() * 31 + text.hashCode();
    }
}
