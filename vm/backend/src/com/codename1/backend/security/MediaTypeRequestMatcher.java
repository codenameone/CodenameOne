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
package com.codename1.backend.security;

import com.codename1.backend.HttpServer;
import java.util.ArrayList;
import java.util.List;

/// Matches a request whose `Accept` header admits one of the given media types,
/// as Spring's MediaTypeRequestMatcher does. Spring Security uses it to save only
/// top-level page navigations for the post-login redirect:
///
/// ```java
/// MediaTypeRequestMatcher html = new MediaTypeRequestMatcher("text/html");
/// html.setIgnoredMediaTypes("*/*");
/// cache.setRequestMatcher(html);
/// ```
///
/// A requested type matches a wanted one when they are compatible -- `text/*`
/// admits `text/html` -- unless setUseEquals asks for the same type exactly. A
/// requested type listed in setIgnoredMediaTypes is not considered at all, which
/// is how a browser's trailing `*/*` is kept from matching everything. An absent
/// Accept header means `*/*`, as in Spring. Parameters (`;q=0.9`) are ignored.
public final class MediaTypeRequestMatcher implements RequestMatcher {
    private final String[] wanted;
    private final List<String> ignored = new ArrayList<String>();
    private boolean useEquals;

    public MediaTypeRequestMatcher(String... mediaTypes) {
        if (mediaTypes == null || mediaTypes.length == 0) {
            throw new IllegalArgumentException("At least one media type is required");
        }
        wanted = new String[mediaTypes.length];
        for (int i = 0; i < mediaTypes.length; i++) {
            wanted[i] = bare(mediaTypes[i]);
        }
    }

    /// Requested types that never match, such as `*/*`.
    public void setIgnoredMediaTypes(String... mediaTypes) {
        ignored.clear();
        for (String t : mediaTypes) {
            ignored.add(bare(t));
        }
    }

    /// Whether a requested type must equal a wanted one rather than be compatible.
    public void setUseEquals(boolean useEquals) {
        this.useEquals = useEquals;
    }

    @Override
    public boolean matches(HttpServer.Request request) {
        String accept = request.getHeader("Accept");
        if (accept == null || accept.trim().length() == 0) {
            accept = "*/*";
        }
        int start = 0;
        while (start <= accept.length()) {
            int comma = accept.indexOf(',', start);
            String requested = bare(comma < 0 ? accept.substring(start) : accept.substring(start, comma));
            if (requested.length() > 0 && !ignored.contains(requested)) {
                for (String w : wanted) {
                    if (useEquals ? w.equals(requested) : compatible(w, requested)) {
                        return true;
                    }
                }
            }
            if (comma < 0) {
                break;
            }
            start = comma + 1;
        }
        return false;
    }

    private static boolean compatible(String a, String b) {
        int sa = a.indexOf('/');
        int sb = b.indexOf('/');
        if (sa < 0 || sb < 0) {
            return a.equals(b);
        }
        String ta = a.substring(0, sa);
        String tb = b.substring(0, sb);
        String subA = a.substring(sa + 1);
        String subB = b.substring(sb + 1);
        boolean type = "*".equals(ta) || "*".equals(tb) || ta.equals(tb);
        boolean sub = "*".equals(subA) || "*".equals(subB) || subA.equals(subB);
        return type && sub;
    }

    /// The type without parameters, lowered (ASCII) and trimmed.
    private static String bare(String mediaType) {
        String t = mediaType;
        int semi = t.indexOf(';');
        if (semi >= 0) {
            t = t.substring(0, semi);
        }
        t = t.trim();
        char[] chars = t.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            if (chars[i] >= 'A' && chars[i] <= 'Z') {
                chars[i] = (char) (chars[i] + 32);
            }
        }
        return new String(chars);
    }
}
