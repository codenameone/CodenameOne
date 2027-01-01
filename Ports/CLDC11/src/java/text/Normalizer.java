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
package java.text;

/// The normal forms of Unicode text: whether an accented letter is one character or a letter
/// and an accent after it.
///
/// `Normalizer.normalize(text, Normalizer.Form.NFC)` puts them together, so that two texts that
/// look the same are equal. `NFD` takes them apart, and
/// `replaceAll("\\p{M}", "")` then removes the accents, for a search that ignores them.
public final class Normalizer {
    /// The normal forms.
    public enum Form {
        /// Letters and accents apart.
        NFD,
        /// Letters and accents in one character, where there is one.
        NFC,
        /// As `NFD`, and variants such as a ligature or a wide letter become the plain ones.
        NFKD,
        /// As `NFC`, and variants such as a ligature or a wide letter become the plain ones.
        NFKC
    }

    private Normalizer() {
    }

    /// `src` in the normal form `form`.
    public static String normalize(CharSequence src, Form form) {
        return null;
    }

    /// Whether `src` is in the normal form `form`.
    public static boolean isNormalized(CharSequence src, Form form) {
        return false;
    }
}
