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
package com.codenameone.office.nearby;

/// The name a device advertises nearby, carrying the signed-in account's stable
/// user id beside the display name the person typed. Display names change -- a
/// student renames their tablet, or types their name differently next lesson --
/// so the Classroom preset's roster and a teacher's classroom match on the user
/// id and only show the display name.
///
/// The form is `#<length>#<id><display>`: the id goes first and is
/// length-prefixed, so a display name may contain any character, an id may
/// contain any character (an OIDC subject like `auth0|123` included), and the
/// `NearbyMessage.MAX_NAME` cut only ever shortens the display name. A name
/// without the prefix is a device that is not signed in: it has no user id.
public final class NearbyIdentity {
    private NearbyIdentity() {
    }

    /// The advertised name for an account and a display name.
    ///
    /// #### Parameters
    ///
    /// - `userId`: the stable user id, or `null` when nobody signed in
    /// - `display`: the name shown to others
    ///
    /// #### Returns
    ///
    /// the advertised form; just the display name when there is no id
    public static String encode(String userId, String display) {
        String d = display == null ? "" : display;
        if (userId == null || userId.length() == 0) {
            return d;
        }
        return "#" + userId.length() + "#" + userId + d;
    }

    /// The user id an advertised name carries.
    ///
    /// #### Parameters
    ///
    /// - `advertised`: the advertised name
    ///
    /// #### Returns
    ///
    /// the id, or `null` when the name carries none (or is malformed)
    public static String userId(String advertised) {
        int end = idEnd(advertised);
        return end < 0 ? null : advertised.substring(advertised.indexOf('#', 1) + 1, end);
    }

    /// The display part of an advertised name.
    ///
    /// #### Parameters
    ///
    /// - `advertised`: the advertised name
    ///
    /// #### Returns
    ///
    /// the display name, never `null`
    public static String display(String advertised) {
        if (advertised == null) {
            return "";
        }
        int end = idEnd(advertised);
        return end < 0 ? advertised : advertised.substring(end);
    }

    /// The key a roster entry is matched on: the user id when there is one,
    /// else the advertised name itself.
    ///
    /// #### Parameters
    ///
    /// - `advertised`: the advertised name
    ///
    /// #### Returns
    ///
    /// the key, never `null`
    public static String key(String advertised) {
        String id = userId(advertised);
        return id != null ? id : advertised == null ? "" : advertised;
    }

    private static int idEnd(String s) {
        if (s == null || s.length() < 3 || s.charAt(0) != '#') {
            return -1;
        }
        int hash = s.indexOf('#', 1);
        if (hash < 2 || hash > 6) {
            return -1;
        }
        int len = 0;
        for (int i = 1; i < hash; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
            len = len * 10 + (c - '0');
        }
        int end = hash + 1 + len;
        return len == 0 || end > s.length() ? -1 : end;
    }
}
