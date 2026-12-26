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
package com.codename1.art;

/// A comment on an artwork: a thread root, or a reply to one. Immutable.
public final class ArtComment {
    /// The comment id, unique within the document.
    public final String id;
    /// The id of the thread root this replies to, or null for a root.
    public final String parentId;
    /// Who wrote it.
    public final String author;
    /// When, as ISO-8601, or an empty string.
    public final String date;
    /// The text.
    public final String text;
    /// The id of the art node it is on, or null.
    public final String nodeId;
    /// Horizontal position on the artwork, in document units.
    public final double x;
    /// Vertical position on the artwork, in document units.
    public final double y;
    /// Whether the thread is resolved.
    public final boolean resolved;

    /// Creates a comment.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    /// - `parentId`: the thread root's id, or null for a root
    /// - `author`: the author
    /// - `date`: ISO-8601 date, or null for none
    /// - `text`: the text
    /// - `nodeId`: the node it is on, or null
    /// - `x`: horizontal position
    /// - `y`: vertical position
    /// - `resolved`: whether the thread is resolved
    public ArtComment(String id, String parentId, String author, String date, String text,
            String nodeId, double x, double y, boolean resolved) {
        this.id = id == null ? "" : id;
        this.parentId = parentId;
        this.author = author == null ? "" : author;
        this.date = date == null ? "" : date;
        this.text = text == null ? "" : text;
        this.nodeId = nodeId;
        this.x = x;
        this.y = y;
        this.resolved = resolved;
    }
}
