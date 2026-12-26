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

/// The exact markup a block was read from, kept on the block so that writing an unedited block
/// to the same format reproduces it byte for byte.
final class MarkupSource {
    final Document.Format format;
    final String text;

    /// How many blocks this source covers: 1 for most, the block count of a construct read
    /// into several blocks (a list, a figure and its caption) on its first block, and 0 on the
    /// blocks after the first, whose source is the empty string.
    int span = 1;

    MarkupSource(Document.Format format, String text) {
        this.format = format;
        this.text = text;
    }

    static String of(Block b, Document.Format format) {
        MarkupSource m = null;
        if (b instanceof Paragraph) {
            m = ((Paragraph) b).markup;
        } else if (b instanceof Table) {
            m = ((Table) b).markup;
        } else if (b instanceof Picture) {
            m = ((Picture) b).markup;
        }
        return m != null && m.format == format ? m.text : null;
    }

    /// The block without its memo, as an edit would leave it.
    static Block strip(Block b) {
        if (b instanceof Paragraph && ((Paragraph) b).markup != null) {
            Paragraph p = (Paragraph) b;
            return p.withText(p.text);
        }
        if (b instanceof Table && ((Table) b).markup != null) {
            Table t = (Table) b;
            return t.withHeaderRows(t.headerRows);
        }
        if (b instanceof Picture && ((Picture) b).markup != null) {
            Picture p = (Picture) b;
            return p.withSize(p.width, p.height);
        }
        return b;
    }

    static <T extends Block> T attach(T b, Document.Format format, String text) {
        return attach(b, format, text, 1);
    }

    static <T extends Block> T attach(T b, Document.Format format, String text, int span) {
        MarkupSource m = new MarkupSource(format, text);
        m.span = span;
        if (b instanceof Paragraph) {
            ((Paragraph) b).markup = m;
        } else if (b instanceof Table) {
            ((Table) b).markup = m;
        } else if (b instanceof Picture) {
            ((Picture) b).markup = m;
        }
        return b;
    }
}
