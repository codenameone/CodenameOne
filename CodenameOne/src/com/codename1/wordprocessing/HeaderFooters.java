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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// The headers and footers of one section: the default pair, and optionally a first-page pair
/// and an even-page pair. A section break that carries none is linked to the previous section
/// and repeats its headers and footers.
public final class HeaderFooters {
    /// The header of every page that has no more specific one; empty for none.
    public final List<Block> header;

    /// The footer of every page that has no more specific one; empty for none.
    public final List<Block> footer;

    /// The header of the section's first page, or null to use `header`.
    public final List<Block> firstHeader;

    /// The footer of the section's first page, or null to use `footer`.
    public final List<Block> firstFooter;

    /// The header of even pages, or null to use `header`.
    public final List<Block> evenHeader;

    /// The footer of even pages, or null to use `footer`.
    public final List<Block> evenFooter;

    // the Word header and footer parts a section names for a page kind it does not show (a
    // first page header without a title page, an even one without odd and even pages), as
    // the file wrote them, by slot: header first, header even, footer first, footer even;
    // null when the set was not read from Word or names none
    String[] hiddenDocx;

    /// Creates a set.
    ///
    /// #### Parameters
    ///
    /// - `header`: the default header, or null for none
    ///
    /// - `footer`: the default footer, or null for none
    ///
    /// - `firstHeader`: the first page's header, or null to use `header`
    ///
    /// - `firstFooter`: the first page's footer, or null to use `footer`
    ///
    /// - `evenHeader`: the even pages' header, or null to use `header`
    ///
    /// - `evenFooter`: the even pages' footer, or null to use `footer`
    public HeaderFooters(List<Block> header, List<Block> footer, List<Block> firstHeader,
            List<Block> firstFooter, List<Block> evenHeader, List<Block> evenFooter) {
        this.header = copy(header, false);
        this.footer = copy(footer, false);
        this.firstHeader = copy(firstHeader, true);
        this.firstFooter = copy(firstFooter, true);
        this.evenHeader = copy(evenHeader, true);
        this.evenFooter = copy(evenFooter, true);
    }

    static List<Block> copy(List<Block> value, boolean nullable) {
        if (value == null) {
            return nullable ? null : Collections.<Block>emptyList();
        }
        List<Block> out = new ArrayList<Block>();
        for (Block b : value) {
            if (b != null && !(b instanceof SectionBreak)) {
                out.add(b);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /// Whether the set has a first-page pair.
    ///
    /// #### Returns
    ///
    /// true when the first page differs
    public boolean hasFirst() {
        return firstHeader != null || firstFooter != null;
    }

    /// Whether the set has an even-page pair.
    ///
    /// #### Returns
    ///
    /// true when odd and even pages differ
    public boolean hasEven() {
        return evenHeader != null || evenFooter != null;
    }

    /// The header a page shows.
    ///
    /// #### Parameters
    ///
    /// - `first`: whether the page is the first of its section
    ///
    /// - `even`: whether the page number is even
    ///
    /// #### Returns
    ///
    /// the header blocks
    public List<Block> headerFor(boolean first, boolean even) {
        return pick(header, firstHeader, evenHeader, first, even);
    }

    /// The footer a page shows.
    ///
    /// #### Parameters
    ///
    /// - `first`: whether the page is the first of its section
    ///
    /// - `even`: whether the page number is even
    ///
    /// #### Returns
    ///
    /// the footer blocks
    public List<Block> footerFor(boolean first, boolean even) {
        return pick(footer, firstFooter, evenFooter, first, even);
    }

    private static List<Block> pick(List<Block> def, List<Block> first, List<Block> even,
            boolean isFirst, boolean isEven) {
        if (isFirst && first != null) {
            return first;
        }
        if (isEven && even != null) {
            return even;
        }
        return def;
    }

    private static boolean same(List<Block> a, List<Block> b) {
        return a == null ? b == null : a.equals(b);
    }

    /// Whether two sets hold the same content, block ids aside: each copy a file holds is read
    /// with ids of its own.
    ///
    /// #### Parameters
    ///
    /// - `other`: the other set
    ///
    /// #### Returns
    ///
    /// true when every list holds the same blocks
    public boolean sameContent(HeaderFooters other) {
        return other != null && sameBlocks(header, other.header)
                && sameBlocks(footer, other.footer) && sameBlocks(firstHeader, other.firstHeader)
                && sameBlocks(firstFooter, other.firstFooter)
                && sameBlocks(evenHeader, other.evenHeader)
                && sameBlocks(evenFooter, other.evenFooter);
    }

    static boolean sameBlocks(List<Block> a, List<Block> b) {
        if (a == null || b == null) {
            return a == null && b == null;
        }
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!a.get(i).withId("x").equals(b.get(i).withId("x"))) {
                return false;
            }
        }
        return true;
    }

    /// Two sets are equal when every list is.
    ///
    /// #### Parameters
    ///
    /// - `o`: the other object
    ///
    /// #### Returns
    ///
    /// true when equal
    @Override
    public boolean equals(Object o) {
        if (!(o instanceof HeaderFooters)) {
            return false;
        }
        HeaderFooters h = (HeaderFooters) o;
        return header.equals(h.header) && footer.equals(h.footer)
                && same(firstHeader, h.firstHeader) && same(firstFooter, h.firstFooter)
                && same(evenHeader, h.evenHeader) && same(evenFooter, h.evenFooter);
    }

    /// A hash consistent with `equals`.
    ///
    /// #### Returns
    ///
    /// the hash
    @Override
    public int hashCode() {
        return header.hashCode() * 31 + footer.hashCode();
    }
}
