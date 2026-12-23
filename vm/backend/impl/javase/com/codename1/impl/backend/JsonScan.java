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
package com.codename1.impl.backend;

/// Finds where a run of plain bytes ends, for [JsonStream] and the request
/// body's UTF-8 check.
///
/// This is the JDK side, a loop over the bytes. The native twin reads them
/// eight at a time.
public final class JsonScan {
    private JsonScan() {
    }

    /// The index of the first byte of `bytes` from `from` that is not ASCII.
    ///
    /// @param bytes the bytes; not null
    /// @param from the first index looked at
    /// @param to one past the last index looked at
    /// @return that index, or `to` when every byte is ASCII; `from` when the
    ///     range is not inside the array
    public static int asciiEnd(byte[] bytes, int from, int to) {
        if (from < 0 || to > bytes.length || from > to) {
            return from;
        }
        int at = from;
        while (at < to && bytes[at] >= 0) {
            at++;
        }
        return at;
    }

    /// The index of the first byte of `bytes` from `from` that cannot stand for
    /// itself inside a JSON string: a quote, a backslash, a control character
    /// or anything that is not ASCII.
    ///
    /// @param bytes the bytes; not null
    /// @param from the first index looked at
    /// @param to one past the last index looked at
    /// @return that index, or `to` when there is none; `from` when the range is
    ///     not inside the array
    public static int plainEnd(byte[] bytes, int from, int to) {
        if (from < 0 || to > bytes.length || from > to) {
            return from;
        }
        int at = from;
        while (at < to) {
            int c = bytes[at];
            if (c < 0x20 || c == '"' || c == '\\') {
                break;
            }
            at++;
        }
        return at;
    }
}
