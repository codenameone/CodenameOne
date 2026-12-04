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
package com.codenameone.office.model;

import com.codename1.collab.Op;
import com.codename1.collab.OpId;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentCompare;
import com.codename1.wordprocessing.Paragraph;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/// Versions you can follow: what changed between two saved versions of a document, and for
/// each changed paragraph who changed it last and in which version that change first
/// appeared. The answer comes from the operation history: every operation's id names the
/// replica that made it, and a version records the version vector it was taken at, so the
/// first version whose vector covers an operation is when that edit was saved.
public final class VersionHistory {
    /// The prefix the word processor's root part keeps its shared state under (`DocSync`).
    public static final String ROOT = "root/";

    private VersionHistory() {
    }

    /// One changed paragraph of a comparison.
    public static final class Change {
        /// The block's id, which `DocumentCompare.restoreBlock` takes.
        public final String blockId;
        /// Its text in the older version, or null when it is new.
        public final String before;
        /// Its text in the newer version.
        public final String after;
        /// The replica that last changed it, or null when the history does not say.
        public final String author;
        /// When that change was first saved in a version, or -1 when no version has it yet
        /// or the history does not say.
        public final long when;

        Change(String blockId, String before, String after, String author, long when) {
            this.blockId = blockId;
            this.before = before;
            this.after = after;
            this.author = author;
            this.when = when;
        }
    }

    /// Writes a version vector as `replica=counter` pairs separated by commas, which
    /// `OpId.isValidReplica` guarantees a replica cannot contain.
    ///
    /// #### Parameters
    ///
    /// - `clock`: the vector
    ///
    /// #### Returns
    ///
    /// the text, sorted by replica
    public static String encodeClock(Map<String, Long> clock) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Long> e : new TreeMap<String, Long>(clock).entrySet()) {
            if (b.length() > 0) {
                b.append(',');
            }
            b.append(e.getKey()).append('=').append(e.getValue().longValue());
        }
        return b.toString();
    }

    /// Reads what `encodeClock` wrote; a damaged pair is skipped.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text, or null
    ///
    /// #### Returns
    ///
    /// the vector, empty for null
    public static Map<String, Long> decodeClock(String text) {
        Map<String, Long> out = new HashMap<String, Long>();
        if (text == null) {
            return out;
        }
        int start = 0;
        while (start < text.length()) {
            int end = text.indexOf(',', start);
            if (end < 0) {
                end = text.length();
            }
            int eq = text.lastIndexOf('=', end - 1);
            if (eq > start) {
                try {
                    out.put(text.substring(start, eq), Long.valueOf(Long.parseLong(text.substring(eq + 1, end))));
                } catch (NumberFormatException ignore) {
                    // a damaged pair says nothing about that replica
                }
            }
            start = end + 1;
        }
        return out;
    }

    /// The last operation in the history that changed a block of the word processor: its
    /// text, or its stored form.
    ///
    /// #### Parameters
    ///
    /// - `history`: the operations, oldest first
    ///
    /// - `blockId`: the block
    ///
    /// #### Returns
    ///
    /// the operation's id, or null
    public static OpId lastChange(List<Op> history, String blockId) {
        String text = ROOT + "t/" + blockId;
        String map = ROOT + "block";
        for (int i = history.size() - 1; i >= 0; i--) {
            Op op = history.get(i);
            if (text.equals(op.getTarget()) || (map.equals(op.getTarget()) && blockId.equals(op.getKey()))) {
                return op.getId();
            }
        }
        return null;
    }

    /// When an operation was first saved: the time of the oldest version whose vector covers it.
    ///
    /// #### Parameters
    ///
    /// - `id`: the operation
    ///
    /// - `versions`: the versions, oldest first
    ///
    /// #### Returns
    ///
    /// the time, or -1 when no version has it
    public static long savedAt(OpId id, List<VersionStore.Version> versions) {
        for (VersionStore.Version v : versions) {
            Long c = decodeClock(v.clock).get(id.getReplica());
            if (c != null && c.longValue() >= id.getCounter()) {
                return v.time;
            }
        }
        return -1;
    }

    /// The paragraphs that differ between two versions, each with who changed it last and when.
    ///
    /// #### Parameters
    ///
    /// - `older`: the earlier document
    ///
    /// - `newer`: the later document
    ///
    /// - `history`: the operation history, oldest first
    ///
    /// - `versions`: the saved versions, oldest first
    ///
    /// #### Returns
    ///
    /// the changes, in the newer document's order
    public static List<Change> compare(Document older, Document newer, List<Op> history,
            List<VersionStore.Version> versions) {
        List<Change> out = new ArrayList<Change>();
        for (String id : DocumentCompare.changedBlocks(older, newer)) {
            int was = older.indexOf(id);
            OpId op = lastChange(history, id);
            out.add(new Change(id, was < 0 ? null : text(older.blocks.get(was)),
                    text(newer.blocks.get(newer.indexOf(id))),
                    op == null ? null : op.getReplica(), op == null ? -1 : savedAt(op, versions)));
        }
        return out;
    }

    private static String text(Block b) {
        if (b instanceof Paragraph) {
            return ((Paragraph) b).text.plainText();
        }
        return "[" + b.id() + "]";
    }

    /// The name to show for the author of a version or a change: the person the file records
    /// behind the replica, "You" for this device's own replica, "Someone" for any other.
    ///
    /// #### Parameters
    ///
    /// - `author`: the replica id (or a name an older file stored), may be null
    ///
    /// - `names`: replica id to display name
    ///
    /// - `localReplica`: this device's replica, or null
    ///
    /// #### Returns
    ///
    /// the display name, or null when there is no author
    public static String authorName(String author, Map<String, String> names, String localReplica) {
        if (author == null) {
            return null;
        }
        String n = names == null ? null : names.get(author);
        if (n != null) {
            return n;
        }
        if (author.equals(localReplica)) {
            return "You";
        }
        // a replica id is digits and lower case letters; anything else is a name an older
        // file stored as the author
        for (int i = 0; i < author.length(); i++) {
            char c = author.charAt(i);
            if (!(c >= '0' && c <= '9') && !(c >= 'a' && c <= 'z')) {
                return author;
            }
        }
        return "Someone";
    }
}
