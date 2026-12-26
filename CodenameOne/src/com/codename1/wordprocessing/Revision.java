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

/// A tracked change on a run of text: who inserted or deleted it and when. A deleted run stays in
/// the text until the revision is accepted or rejected, and readers of the document's plain text
/// skip it.
public final class Revision {
    /// Text that was inserted.
    public static final String INSERT = "insert";

    /// Text that was deleted.
    public static final String DELETE = "delete";

    /// Text moved away from here: it reads as deleted, and accepting the move removes it.
    public static final String MOVE_FROM = "moveFrom";

    /// Text moved to here: it reads as inserted, and rejecting the move removes it.
    public static final String MOVE_TO = "moveTo";

    /// Properties changed: a table's, row's or cell's tracked property change (Word's
    /// `w:tblPrChange`, `w:trPrChange`, `w:tcPrChange`). Rejecting it puts the earlier
    /// properties back; accepting it keeps the current ones.
    public static final String PROPERTY_CHANGE = "propertyChange";

    /// The revision's id.
    public final String id;

    /// `INSERT`, `DELETE`, `MOVE_FROM` or `MOVE_TO`.
    public final String kind;

    /// Who made the change.
    public final String author;

    /// When, as an ISO 8601 date and time, or empty.
    public final String date;

    /// For a move, the name that pairs where the text went from with where it went to, or
    /// empty.
    public final String name;

    /// The move this insertion or deletion was made inside (text inserted into or deleted from
    /// moved text), or null.
    public final Revision move;

    /// Creates a revision.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id, or null
    ///
    /// - `kind`: `INSERT` or `DELETE`; anything else means `INSERT`
    ///
    /// - `author`: the author, or null
    ///
    /// - `date`: the date, or null
    public Revision(String id, String kind, String author, String date) {
        this(id, kind, author, date, null);
    }

    /// Creates a revision that may be one end of a move.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id, or null
    ///
    /// - `kind`: `INSERT`, `DELETE`, `MOVE_FROM` or `MOVE_TO`; anything else means `INSERT`
    ///
    /// - `author`: the author, or null
    ///
    /// - `date`: the date, or null
    ///
    /// - `name`: for a move, the name pairing its two ends, or null
    public Revision(String id, String kind, String author, String date, String name) {
        this(id, kind, author, date, name, null);
    }

    /// Creates a revision made inside a move: an insertion into, or a deletion from, moved text.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id, or null
    ///
    /// - `kind`: `INSERT`, `DELETE`, `MOVE_FROM` or `MOVE_TO`; anything else means `INSERT`
    ///
    /// - `author`: the author, or null
    ///
    /// - `date`: the date, or null
    ///
    /// - `name`: for a move, the name pairing its two ends, or null
    ///
    /// - `move`: the move enclosing this change, or the insertion enclosing this deletion;
    ///   ignored otherwise
    public Revision(String id, String kind, String author, String date, String name, Revision move) {
        this.id = id == null ? "" : id;
        this.kind = DELETE.equals(kind) ? DELETE : MOVE_FROM.equals(kind) ? MOVE_FROM
                : MOVE_TO.equals(kind) ? MOVE_TO : PROPERTY_CHANGE.equals(kind) ? PROPERTY_CHANGE : INSERT;
        this.author = author == null ? "" : author;
        this.date = date == null ? "" : date;
        this.name = name == null || !isMove() ? "" : name;
        // a move around a change, or an insertion around its own deletion (a deleted insertion)
        this.move = move != null && !isMove() && (move.isMove()
                || INSERT.equals(move.kind) && DELETE.equals(this.kind)) ? move : null;
    }

    /// Whether this is one end of a move.
    ///
    /// #### Returns
    ///
    /// true for `MOVE_FROM` and `MOVE_TO`
    public boolean isMove() {
        return MOVE_FROM.equals(kind) || MOVE_TO.equals(kind);
    }

    /// Whether this is a deletion.
    ///
    /// #### Returns
    ///
    /// true for `DELETE` and `MOVE_FROM`
    public boolean isDeletion() {
        return DELETE.equals(kind) || MOVE_FROM.equals(kind);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Revision)) {
            return false;
        }
        Revision r = (Revision) o;
        return id.equals(r.id) && kind.equals(r.kind) && author.equals(r.author) && date.equals(r.date)
                && name.equals(r.name)
                && (move == null ? r.move == null : move.equals(r.move));
    }

    @Override
    public int hashCode() {
        return (id.hashCode() * 31 + kind.hashCode()) * 31 + author.hashCode();
    }
}
