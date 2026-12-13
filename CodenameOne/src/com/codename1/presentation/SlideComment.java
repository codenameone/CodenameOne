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
package com.codename1.presentation;

/// A comment on a slide: a thread root, or a reply to one. Immutable.
public final class SlideComment {
    /// The comment id, unique within the slide.
    public final String id;
    /// The id of the thread root this replies to, or null for a root.
    public final String parentId;
    /// Who wrote it.
    public final String author;
    /// When, as ISO-8601, or an empty string.
    public final String date;
    /// The text.
    public final String text;
    /// The id of the slide element it is on, or null.
    public final String elementId;
    /// Horizontal position on the slide, in slide units.
    public final double x;
    /// Vertical position on the slide, in slide units.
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
    /// - `elementId`: the element it is on, or null
    /// - `x`: horizontal position
    /// - `y`: vertical position
    /// - `resolved`: whether the thread is resolved
    public SlideComment(String id, String parentId, String author, String date, String text,
            String elementId, double x, double y, boolean resolved) {
        this.id = id == null ? "" : id;
        this.parentId = parentId;
        this.author = author == null ? "" : author;
        this.date = date == null ? "" : date;
        this.text = text == null ? "" : text;
        this.elementId = elementId;
        this.x = x;
        this.y = y;
        this.resolved = resolved;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof SlideComment)) {
            return false;
        }
        SlideComment c = (SlideComment) o;
        return eq(id, c.id) && eq(parentId, c.parentId) && eq(author, c.author) && eq(date, c.date)
                && eq(text, c.text) && eq(elementId, c.elementId) && Double.doubleToLongBits(x) == Double.doubleToLongBits(c.x)
                && Double.doubleToLongBits(y) == Double.doubleToLongBits(c.y) && resolved == c.resolved;
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    @Override
    public int hashCode() {
        return (id == null ? 0 : id.hashCode()) * 31 + (text == null ? 0 : text.hashCode()) + (resolved ? 1 : 0);
    }
}
