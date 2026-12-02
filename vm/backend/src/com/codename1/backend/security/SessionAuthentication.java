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

/// What happens to the session, and to the CSRF token, when a user signs in.
final class SessionAuthentication {
    static final int CHANGE_SESSION_ID = 0;
    static final int NEW_SESSION = 1;
    static final int NONE = 2;

    private final int fixation;
    private final boolean stateless;
    private final int maximumSessions;
    private final boolean preventsLogin;
    private final SessionRegistry registry;

    SessionAuthentication(int fixation, boolean stateless) {
        this(fixation, stateless, 0, false, null);
    }

    SessionAuthentication(int fixation, boolean stateless, int maximumSessions,
                          boolean preventsLogin, SessionRegistry registry) {
        this.fixation = fixation;
        this.stateless = stateless;
        this.maximumSessions = maximumSessions;
        this.preventsLogin = preventsLogin;
        this.registry = registry;
    }

    /// Before the user is signed in: enforces `maximumSessions`, refusing the
    /// sign-in or expiring the least recently used sessions, then guards the
    /// session against fixation.
    void onAuthentication(HttpServer.Request request, Authentication authentication) {
        if (registry != null && !stateless && authentication != null
                && authentication.getName() != null) {
            HttpSession current = request.getSession(false);
            String currentId = current == null ? null : current.getId();
            // Counted, then registered after the context is saved: two sign-ins of
            // one user in the same instant can both pass. Spring's
            // ConcurrentSessionControlAuthenticationStrategy has the same window; the
            // limit is a policy on users, not a lock against a racing client.
            java.util.List<SessionInformation> live =
                    registry.getAllSessions(authentication.getName(), false);
            int others = 0;
            for (SessionInformation s : live) {
                if (!s.getSessionId().equals(currentId)) {
                    others++;
                }
            }
            if (others >= maximumSessions) {
                if (preventsLogin) {
                    throw new SessionAuthenticationException("Maximum sessions of "
                            + maximumSessions + " for this principal exceeded");
                }
                int excess = others - maximumSessions + 1;
                for (SessionInformation s : live) {
                    if (excess > 0 && !s.getSessionId().equals(currentId)) {
                        s.expireNow();
                        excess--;
                    }
                }
            }
            if (currentId != null) {
                registry.removeSessionInformation(currentId);
            }
        }
        onAuthentication(request);
    }

    /// After the context is saved, when the session -- created by the save if
    /// there was none -- has its final id: counts it for the user.
    void registered(HttpServer.Request request, Authentication authentication) {
        if (registry == null || stateless || authentication == null) {
            return;
        }
        HttpSession session = request.getSession(false);
        if (session != null && session.isValid()) {
            registry.registerNewSession(session.getId(), authentication.getName(),
                    session.getMaxInactiveInterval());
        }
    }

    /// A session id that is about to change without a sign-in -- the second
    /// factor's pending step -- is forgotten, so the user who held it is not
    /// counted, or blocked, by an entry nobody can reach any more.
    void forget(String sessionId) {
        if (registry != null && sessionId != null) {
            registry.removeSessionInformation(sessionId);
        }
    }

    void onAuthentication(HttpServer.Request request) {
        if (!stateless) {
            HttpSession session = request.getSession(false);
            if (session != null) {
                if (fixation == CHANGE_SESSION_ID) {
                    // An id the client held before it signed in is one somebody
                    // else may have planted on it.
                    session.changeSessionId();
                } else if (fixation == NEW_SESSION) {
                    session.invalidate();
                    request.getSession(true);
                }
            }
        }
        CsrfFilter.rotate(request);
    }
}
