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
package com.codename1.backend;

/// The bulk copy behind [Json#writeString(String, ByteSink)]: a string that
/// needs no JSON escape is its own bytes.
///
/// This is the JDK side, a loop over the characters. The native twin reads the
/// bytes of a Latin-1 string eight at a time.
final class JsonText {
    private JsonText() {
    }

    /// Copies `value` into `target` from `at` when every character of it is
    /// printable ASCII other than a quote and a backslash, which is when the
    /// string is its own JSON spelling.
    ///
    /// @param value the string; not null
    /// @param target where the bytes go; there must be room for `value.length()`
    ///     of them from `at`
    /// @param at the index of the first byte written
    /// @return true when the whole string was copied; false when it has a
    ///     character that needs escaping or encoding, and then bytes from `at`
    ///     on may have been written and mean nothing
    static boolean copyPlain(String value, byte[] target, int at) {
        int n = value.length();
        if (at < 0 || n > target.length - at) {
            return false;
        }
        for (int iter = 0 ; iter < n ; iter++) {
            char c = value.charAt(iter);
            if (c < 0x20 || c >= 0x80 || c == '"' || c == '\\') {
                return false;
            }
            target[at + iter] = (byte) c;
        }
        return true;
    }
}
