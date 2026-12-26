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

/// A page or column break inside a paragraph's text: what follows it starts on the next page,
/// or in the next column. It takes one `RichText.OBJECT` character, anywhere in the text, so
/// saving keeps it a break rather than turning it into a line break. (A paragraph can also
/// start on a new page through its own [Paragraph#pageBreak], which is a property of the
/// paragraph, not a character of it.)
///
/// A format with no inline break of its own shows it as a line break, its [#displayText()].
public final class TextBreak implements Inline {
    /// A break to the next page.
    public static final String PAGE = "page";

    /// A break to the next column, or to the next page where the section has one column.
    public static final String COLUMN = "column";

    /// The shared page break.
    public static final TextBreak PAGE_BREAK = new TextBreak(PAGE);

    /// The shared column break.
    public static final TextBreak COLUMN_BREAK = new TextBreak(COLUMN);

    /// `PAGE` or `COLUMN`.
    public final String kind;

    private TextBreak(String kind) {
        this.kind = kind;
    }

    /// The break of a kind: `COLUMN` for a column break, a page break for anything else.
    ///
    /// #### Parameters
    ///
    /// - `kind`: `PAGE` or `COLUMN`
    ///
    /// #### Returns
    ///
    /// the shared break of that kind
    public static TextBreak of(String kind) {
        return COLUMN.equals(kind) ? COLUMN_BREAK : PAGE_BREAK;
    }

    /// Whether this is a page break.
    ///
    /// #### Returns
    ///
    /// true for `PAGE`
    public boolean isPage() {
        return PAGE.equals(kind);
    }

    @Override
    public String displayText() {
        return "\n";
    }
}
