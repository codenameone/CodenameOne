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
package com.codenameone.office.server;

import java.util.ArrayList;
import java.util.List;

/// Splits a string on one separator character, keeping empty pieces.
///
/// `String.split` is a regular expression method the native server's class library does not
/// have, so the server built on the JVM and failed to compile natively. This is the one the
/// server uses on both.
public final class Split {
    private Split() {
    }

    /// Returns the pieces of `text` between occurrences of `separator`, empty pieces
    /// included, so `"a,,b"` gives three and `""` gives one empty piece.
    ///
    /// #### Parameters
    ///
    /// - `text`: the string to split
    /// - `separator`: the character between pieces
    ///
    /// #### Returns
    ///
    /// the pieces, in order
    public static List<String> on(String text, char separator) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        int at = text.indexOf(separator);
        while (at >= 0) {
            out.add(text.substring(start, at));
            start = at + 1;
            at = text.indexOf(separator, start);
        }
        out.add(text.substring(start));
        return out;
    }
}
