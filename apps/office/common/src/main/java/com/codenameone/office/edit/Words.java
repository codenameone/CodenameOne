/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codenameone.office.edit;

import java.util.ArrayList;
import java.util.List;

/// Splitting typed command arguments, without regular expressions: `String.split` takes a
/// pattern, and the device's class library has no regular expressions.
final class Words {
    private Words() {
    }

    /// The words of a text, separated by spaces, tabs or commas.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text, or null
    ///
    /// #### Returns
    ///
    /// the words, none for blank text
    static String[] of(String text) {
        List<String> out = new ArrayList<String>();
        StringBuilder w = new StringBuilder();
        String t = text == null ? "" : text;
        for (int i = 0; i <= t.length(); i++) {
            char c = i < t.length() ? t.charAt(i) : ' ';
            if (c == ' ' || c == '\t' || c == ',') {
                if (w.length() > 0) {
                    out.add(w.toString());
                    w.setLength(0);
                }
            } else {
                w.append(c);
            }
        }
        return out.toArray(new String[out.size()]);
    }

    /// A text with its digits removed, which leaves a column's letters of a cell address.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    ///
    /// #### Returns
    ///
    /// the text without digits
    static String letters(String text) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                b.append(c);
            }
        }
        return b.toString();
    }
}
