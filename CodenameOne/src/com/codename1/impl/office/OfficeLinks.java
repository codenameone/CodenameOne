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
package com.codename1.impl.office;

/// Decides which hyperlinks taken from a document may be handed to the platform.
///
/// A link in a document is written by whoever wrote the document. Handed to
/// `Display.execute` as it is, a `file:` link opens or launches a local file (an executable
/// on a desktop), `javascript:` and `data:` run script in a browser, and a custom scheme
/// starts whatever application registered it -- the "click to run" class of document attack.
/// Only schemes that open a page, compose a message or dial are followed; anything else, a
/// relative path included, is refused. Scheme names are compared without case folding by
/// locale.
public final class OfficeLinks {
    private static final String[] SAFE = {"http:", "https:", "mailto:", "tel:"};

    private OfficeLinks() {
    }

    /// Whether a link from a document may be opened outside the application.
    ///
    /// #### Parameters
    ///
    /// - `link`: the link target as the document gives it
    ///
    /// #### Returns
    ///
    /// true for an `http`, `https`, `mailto` or `tel` link with no control characters
    public static boolean isSafeExternal(String link) {
        if (link == null) {
            return false;
        }
        String t = link.trim();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                return false;
            }
        }
        for (String s : SAFE) {
            if (t.length() > s.length() && t.regionMatches(true, 0, s, 0, s.length())) {
                return true;
            }
        }
        return false;
    }
}
