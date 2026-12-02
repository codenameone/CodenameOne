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
import java.util.List;

/// How a chain signs a user in to a session, once some mechanism has
/// established who they are. One per chain, shared by every mechanism of it,
/// so that each ends the same way:
///
/// 1. the chain's [SecondFactorPolicy], if it has one, may hold the sign-in
///    back and answer the request itself;
/// 2. the session id changes and the CSRF token is replaced;
/// 3. the authentication becomes the request's and is saved for later ones;
/// 4. what follows a sign-in is told -- remember-me issues its cookie;
/// 5. the mechanism's [AuthenticationSuccessHandler] answers.
///
/// A sign-in filter calls [#success] with what its [AuthenticationManager]
/// returned, and [#failure] when it was refused. What finishes a held-back
/// sign-in -- the filter that takes the one-time code -- calls [#complete].
public final class SessionSignIn {
    /// What is told of a sign-in besides the chain itself.
    interface Listener {
        /// Whether this request asks for what the listener does: to be
        /// remembered. Asked at the first factor, answered back at the end.
        boolean requested(HttpServer.Request request);

        /// @param secondFactor whether the sign-in passed a second factor: a
        /// code after the first, or a first that was two already
        void success(HttpServer.Request request, Authentication authentication, boolean requested,
                     boolean secondFactor);

        void failure(HttpServer.Request request);
    }

    private final SecurityContextRepository repository;
    private final SessionAuthentication sessionAuthentication;
    private final List<Listener> listeners;
    private final SecondFactorPolicy secondFactor;

    SessionSignIn(SecurityContextRepository repository, SessionAuthentication sessionAuthentication,
                  List<Listener> listeners, SecondFactorPolicy secondFactor) {
        this.repository = repository;
        this.sessionAuthentication = sessionAuthentication;
        this.listeners = listeners;
        this.secondFactor = secondFactor;
    }

    /// A mechanism accepted `authentication`: signs the user in, unless the
    /// chain asks for a second factor first.
    ///
    /// @return the answer to the request
    public HttpServer.Response success(HttpServer.Request request, Authentication authentication,
                                       AuthenticationSuccessHandler handler) throws Exception {
        return success(request, authentication, handler, false);
    }

    /// A mechanism accepted `authentication`, and says whether what it checked
    /// was two factors already.
    ///
    /// A passkey whose authenticator verified the user -- a fingerprint, a
    /// PIN -- is something they have and something they are or know, in one
    /// step: asking for a one-time code after it would add nothing, so the
    /// chain's [SecondFactorPolicy] is not consulted. A mechanism that checked
    /// one factor passes false, and the policy decides as it does for a
    /// password.
    ///
    /// @param secondFactorSatisfied true when the sign-in needs no second
    /// factor whatever the chain's policy would say
    /// @return the answer to the request
    public HttpServer.Response success(HttpServer.Request request, Authentication authentication,
                                       AuthenticationSuccessHandler handler,
                                       boolean secondFactorSatisfied) throws Exception {
        boolean remember = false;
        for (Listener listener : listeners) {
            remember |= listener.requested(request);
        }
        if (secondFactor != null && !secondFactorSatisfied) {
            HttpServer.Response held = secondFactor.intercept(request, authentication, remember);
            if (held != null) {
                // Not signed in yet, and the request must not look as if it were.
                SecurityContextHolder.clearContext();
                return held;
            }
        }
        if (secondFactor != null && secondFactorSatisfied) {
            secondFactor.satisfied(request, authentication);
        }
        return complete(request, authentication, remember, handler,
                secondFactor != null && secondFactorSatisfied);
    }

    /// Signs the user in, with no second factor asked: for the first factor of
    /// a chain without one, and for whatever finishes a sign-in that was held
    /// back.
    ///
    /// @param rememberMe what [SecondFactorPolicy#intercept] was told
    public HttpServer.Response complete(HttpServer.Request request, Authentication authentication,
                                        boolean rememberMe, AuthenticationSuccessHandler handler)
            throws Exception {
        return complete(request, authentication, rememberMe, handler, false);
    }

    /// Signs the user in, and says whether a second factor was part of it.
    /// What finishes a sign-in that was held back passes true, and so a
    /// remember-me cookie issued here is one that may stand for both factors
    /// later; see [MfaConfigurer].
    ///
    /// @param rememberMe what [SecondFactorPolicy#intercept] was told
    /// @param secondFactor whether the user presented a second factor
    public HttpServer.Response complete(HttpServer.Request request, Authentication authentication,
                                        boolean rememberMe, AuthenticationSuccessHandler handler,
                                        boolean secondFactor) throws Exception {
        sessionAuthentication.onAuthentication(request, authentication);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        repository.saveContext(context, request);
        sessionAuthentication.registered(request, authentication);
        for (Listener listener : listeners) {
            listener.success(request, authentication, rememberMe, secondFactor);
        }
        return handler.onAuthenticationSuccess(request, authentication);
    }

    /// A mechanism refused the credentials it was given.
    public void failure(HttpServer.Request request) {
        SecurityContextHolder.clearContext();
        for (Listener listener : listeners) {
            listener.failure(request);
        }
    }

    /// Forgets `sessionId` in the session registry, for a filter that rotates
    /// the id outside a sign-in.
    void forgetSession(String sessionId) {
        sessionAuthentication.forget(sessionId);
    }
}
