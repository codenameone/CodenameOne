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
import com.codename1.backend.HttpSession;

/// Signs out a session that [SessionRegistry] marked expired -- the oldest of a
/// user's sessions when a newer sign-in went past `maximumSessions` -- and
/// keeps every other session's last request current, as Spring Security's
/// filter of the same name does.
final class ConcurrentSessionFilter implements SecurityFilter {
    private final SessionRegistry registry;
    private final String expiredUrl;

    ConcurrentSessionFilter(SessionRegistry registry, String expiredUrl) {
        this.registry = registry;
        this.expiredUrl = expiredUrl;
    }

    @Override
    public HttpServer.Response doFilter(HttpServer.Request request, FilterChain chain)
            throws Exception {
        HttpSession session = request.getSession(false);
        if (session != null && session.isValid()) {
            SessionInformation info = registry.getSessionInformation(session.getId());
            if (info != null) {
                if (info.isExpired()) {
                    registry.removeSessionInformation(session.getId());
                    session.invalidate();
                    SecurityContextHolder.clearContext();
                    if (expiredUrl != null) {
                        return Responses.redirect(expiredUrl);
                    }
                    return Responses.status(401, "This session has been expired (possibly due "
                            + "to multiple concurrent logins being attempted as the same user).");
                }
                registry.refreshLastRequest(session.getId());
            }
        }
        return chain.doFilter(request);
    }
}
