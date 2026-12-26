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

/// How footnotes or endnotes are numbered: the format of the mark, where counting restarts,
/// the number counting starts at and where the notes are placed. A section's page carries
/// its own (`PageSpec.footnoteNumbering()`); a section with none continues the one before.
/// Immutable.
public final class NoteNumbering {
    /// Marks as 1, 2, 3.
    public static final int FORMAT_DECIMAL = PageSpec.NUMBER_DECIMAL;

    /// Marks as i, ii, iii.
    public static final int FORMAT_LOWER_ROMAN = PageSpec.NUMBER_LOWER_ROMAN;

    /// Marks as I, II, III.
    public static final int FORMAT_UPPER_ROMAN = PageSpec.NUMBER_UPPER_ROMAN;

    /// Marks as a, b, c.
    public static final int FORMAT_LOWER_LETTER = PageSpec.NUMBER_LOWER_LETTER;

    /// Marks as A, B, C.
    public static final int FORMAT_UPPER_LETTER = PageSpec.NUMBER_UPPER_LETTER;

    /// Marks as the symbols asterisk, dagger, double dagger and section sign, doubled after
    /// the fourth (Word's "chicago" format).
    public static final int FORMAT_SYMBOLS = 5;

    /// Counting runs through the whole document.
    public static final int RESTART_CONTINUOUS = 0;

    /// Counting restarts in every section.
    public static final int RESTART_SECTION = 1;

    /// Counting restarts on every page.
    public static final int RESTART_PAGE = 2;

    /// Footnotes at the bottom of the page.
    public static final int POSITION_PAGE_BOTTOM = 0;

    /// Footnotes right under the page's last line of text.
    public static final int POSITION_BENEATH_TEXT = 1;

    /// Endnotes at the end of each section.
    public static final int POSITION_SECTION_END = 2;

    /// Endnotes at the end of the document.
    public static final int POSITION_DOCUMENT_END = 3;

    /// Footnotes as Word and LibreOffice start them: 1, 2, 3 through the document.
    public static final NoteNumbering FOOTNOTES = new NoteNumbering(FORMAT_DECIMAL, RESTART_CONTINUOUS, 1,
            POSITION_PAGE_BOTTOM);

    /// Endnotes as Word and LibreOffice start them: i, ii, iii at the end of the document.
    public static final NoteNumbering ENDNOTES = new NoteNumbering(FORMAT_LOWER_ROMAN, RESTART_CONTINUOUS, 1,
            POSITION_DOCUMENT_END);

    private static final String[] SYMBOLS = {"*", "\u2020", "\u2021", "\u00a7"};

    /// The mark format, one of the `FORMAT_` constants.
    public final int format;

    /// Where counting restarts, one of the `RESTART_` constants.
    public final int restart;

    /// The number of the first note, 1 or more.
    public final int start;

    /// Where the notes go, one of the `POSITION_` constants.
    public final int position;

    /// Numbering rules.
    ///
    /// #### Parameters
    ///
    /// - `format`: one of the `FORMAT_` constants
    ///
    /// - `restart`: one of the `RESTART_` constants
    ///
    /// - `start`: the first number, at least 1
    ///
    /// - `position`: one of the `POSITION_` constants
    public NoteNumbering(int format, int restart, int start, int position) {
        this.format = format < FORMAT_DECIMAL || format > FORMAT_SYMBOLS ? FORMAT_DECIMAL : format;
        this.restart = restart < RESTART_CONTINUOUS || restart > RESTART_PAGE ? RESTART_CONTINUOUS : restart;
        this.start = Math.max(1, Math.min(9999, start));
        this.position = position < POSITION_PAGE_BOTTOM || position > POSITION_DOCUMENT_END
                ? POSITION_PAGE_BOTTOM : position;
    }

    /// A copy with another format.
    ///
    /// #### Parameters
    ///
    /// - `value`: one of the `FORMAT_` constants
    ///
    /// #### Returns
    ///
    /// the copy
    public NoteNumbering withFormat(int value) {
        return new NoteNumbering(value, restart, start, position);
    }

    /// A copy with another restart rule.
    ///
    /// #### Parameters
    ///
    /// - `value`: one of the `RESTART_` constants
    ///
    /// #### Returns
    ///
    /// the copy
    public NoteNumbering withRestart(int value) {
        return new NoteNumbering(format, value, start, position);
    }

    /// A copy starting at another number.
    ///
    /// #### Parameters
    ///
    /// - `value`: the first number
    ///
    /// #### Returns
    ///
    /// the copy
    public NoteNumbering withStart(int value) {
        return new NoteNumbering(format, restart, value, position);
    }

    /// A copy with another position.
    ///
    /// #### Parameters
    ///
    /// - `value`: one of the `POSITION_` constants
    ///
    /// #### Returns
    ///
    /// the copy
    public NoteNumbering withPosition(int value) {
        return new NoteNumbering(format, restart, start, value);
    }

    /// The mark of the `index`th note counted, the first being 0.
    ///
    /// #### Parameters
    ///
    /// - `index`: how many notes came before since counting (re)started
    ///
    /// #### Returns
    ///
    /// the mark
    public String mark(int index) {
        int n = start + Math.max(0, index);
        if (format == FORMAT_SYMBOLS) {
            String s = SYMBOLS[(n - 1) % 4];
            StringBuilder b = new StringBuilder();
            for (int i = 0; i <= (n - 1) / 4; i++) {
                b.append(s);
            }
            return b.toString();
        }
        return PageSpec.LETTER.withNumbering(format, 1).formatNumber(n);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof NoteNumbering)) {
            return false;
        }
        NoteNumbering n = (NoteNumbering) o;
        return format == n.format && restart == n.restart && start == n.start && position == n.position;
    }

    @Override
    public int hashCode() {
        return ((format * 31 + restart) * 31 + start) * 31 + position;
    }
}
