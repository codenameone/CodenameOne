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

/// A positional tab: a tab that stops at a place relative to the margins or the indents
/// rather than at the paragraph's tab stops (WordprocessingML's `w:ptab`). It reads as a tab
/// character and lays out as one; the alignment, the base it is measured from and the
/// leader are carried, so a save gives the same mark back.
public final class PositionalTab implements Inline {
    /// `left`, `center` or `right`.
    public final String alignment;

    /// `margin` or `indent`.
    public final String relativeTo;

    /// `none`, `dot`, `hyphen`, `underscore` or `middleDot`.
    public final String leader;

    /// A positional tab.
    ///
    /// #### Parameters
    ///
    /// - `alignment`: `left`, `center` or `right`; null reads as `left`
    ///
    /// - `relativeTo`: `margin` or `indent`; null reads as `margin`
    ///
    /// - `leader`: the fill before the stop; null reads as `none`
    public PositionalTab(String alignment, String relativeTo, String leader) {
        this.alignment = alignment == null ? "left" : alignment;
        this.relativeTo = relativeTo == null ? "margin" : relativeTo;
        this.leader = leader == null ? "none" : leader;
    }

    @Override
    public String displayText() {
        return "\t";
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof PositionalTab)) {
            return false;
        }
        PositionalTab t = (PositionalTab) o;
        return alignment.equals(t.alignment) && relativeTo.equals(t.relativeTo)
                && leader.equals(t.leader);
    }

    @Override
    public int hashCode() {
        return (alignment.hashCode() * 31 + relativeTo.hashCode()) * 31 + leader.hashCode();
    }
}
