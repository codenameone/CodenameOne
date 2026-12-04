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
package com.codenameone.office.search;

import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.Paragraph;

import java.util.List;

/// Reads back the locations [DocumentText] writes, so opening a search hit lands on
/// its passage: the paragraph of a document, the cell of a sheet, the slide of a deck.
public final class SearchJump {
    private SearchJump() {
    }

    /// The first paragraph of `doc` whose text holds `text`.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    /// - `text`: the passage text of the hit
    ///
    /// #### Returns
    ///
    /// the paragraph, or null
    public static Paragraph paragraph(Document doc, String text) {
        if (doc == null || text == null || text.length() == 0) {
            return null;
        }
        return paragraph(doc.blocks, text);
    }

    private static Paragraph paragraph(List<Block> blocks, String text) {
        if (blocks == null) {
            return null;
        }
        for (Block b : blocks) {
            if (b instanceof Paragraph && ((Paragraph) b).plainText().indexOf(text) >= 0) {
                return (Paragraph) b;
            }
        }
        return null;
    }

    /// The sheet name of a cell location `Sheet!B7`.
    ///
    /// #### Parameters
    ///
    /// - `location`: the location
    ///
    /// #### Returns
    ///
    /// the name, or null when it is not a cell
    public static String sheet(String location) {
        int bang = location == null ? -1 : location.lastIndexOf('!');
        return bang > 0 && cell(location).length == 2 ? location.substring(0, bang) : null;
    }

    /// The zero based row and column of a cell location `Sheet!B7`.
    ///
    /// #### Parameters
    ///
    /// - `location`: the location
    ///
    /// #### Returns
    ///
    /// `{row, column}`, or an empty array when it is not a cell
    public static int[] cell(String location) {
        int bang = location == null ? -1 : location.lastIndexOf('!');
        if (bang < 0) {
            return new int[0];
        }
        int at = bang + 1;
        int col = 0;
        while (at < location.length() && location.charAt(at) >= 'A' && location.charAt(at) <= 'Z') {
            col = col * 26 + (location.charAt(at) - 'A' + 1);
            at++;
        }
        int row = 0;
        int digits = 0;
        while (at < location.length() && location.charAt(at) >= '0' && location.charAt(at) <= '9') {
            row = row * 10 + (location.charAt(at) - '0');
            at++;
            digits++;
        }
        if (col == 0 || digits == 0 || row == 0 || at != location.length()) {
            return new int[0];
        }
        return new int[] {row - 1, col - 1};
    }

    /// The zero based slide of a location `Slide 3` or `Slide 3 notes`.
    ///
    /// #### Parameters
    ///
    /// - `location`: the location
    ///
    /// #### Returns
    ///
    /// the index, or -1
    public static int slide(String location) {
        if (location == null || !location.startsWith("Slide ")) {
            return -1;
        }
        int n = 0;
        int at = 6;
        while (at < location.length() && location.charAt(at) >= '0' && location.charAt(at) <= '9') {
            n = n * 10 + (location.charAt(at) - '0');
            at++;
        }
        return at > 6 && n > 0 ? n - 1 : -1;
    }
}
