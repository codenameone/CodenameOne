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

/// Whether a chain uses the HTTP session, and what happens to it at sign-in.
///
/// ```java
/// http.sessionManagement(session ->
///         session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
/// http.sessionManagement(session -> session.maximumSessions(1).expiredUrl("/login?expired"));
/// ```
public final class SessionManagementConfigurer extends SecurityConfigurer {
    private SessionCreationPolicy policy = SessionCreationPolicy.IF_REQUIRED;
    private int fixation = SessionAuthentication.CHANGE_SESSION_ID;
    private int maximumSessions;
    private boolean preventsLogin;
    private String expiredUrl;
    private SessionRegistry registry;

    SessionManagementConfigurer() {
    }

    /// See [SessionCreationPolicy]; `IF_REQUIRED` unless set.
    public SessionManagementConfigurer sessionCreationPolicy(SessionCreationPolicy policy) {
        if (policy == null) {
            throw new IllegalArgumentException("sessionCreationPolicy cannot be null");
        }
        this.policy = policy;
        return this;
    }

    /// What protects a sign-in from a session id planted on the client
    /// beforehand; the id is changed unless set otherwise.
    public SessionManagementConfigurer sessionFixation(
            Customizer<SessionFixationConfigurer> sessionFixationCustomizer) {
        sessionFixationCustomizer.customize(new SessionFixationConfigurer());
        return this;
    }

    /// How many sessions one user may be signed in on at once; unlimited unless
    /// set. A sign-in past the limit expires that user's least recently used
    /// session, whose next request is signed out -- unless
    /// [ConcurrencyControlConfigurer#maxSessionsPreventsLogin] refuses the new
    /// sign-in instead.
    public ConcurrencyControlConfigurer maximumSessions(int maximumSessions) {
        if (maximumSessions < 1) {
            throw new IllegalArgumentException("maximumSessions must be at least 1");
        }
        this.maximumSessions = maximumSessions;
        return new ConcurrencyControlConfigurer();
    }

    SessionCreationPolicy getPolicy() {
        return policy;
    }

    SessionAuthentication strategy() {
        return new SessionAuthentication(fixation, policy == SessionCreationPolicy.STATELESS,
                maximumSessions, preventsLogin, registry());
    }

    private SessionRegistry registry() {
        if (maximumSessions > 0 && registry == null) {
            registry = new SessionRegistry();
        }
        return registry;
    }

    @Override
    public void configure(HttpSecurity http) {
        if (maximumSessions > 0 && policy != SessionCreationPolicy.STATELESS) {
            final SessionRegistry sessions = registry();
            http.addFilter(new ConcurrentSessionFilter(sessions, expiredUrl),
                    HttpSecurity.ORDER_SECURITY_CONTEXT + 1);
            // Signing out forgets the session, so it no longer counts.
            http.logoutHooks().early.add(new ForgetSession(sessions));
        }
    }

    /// Signing out forgets the session, so it no longer counts.
    private static final class ForgetSession implements LogoutHandler {
        private final SessionRegistry sessions;

        ForgetSession(SessionRegistry sessions) {
            this.sessions = sessions;
        }

        @Override
        public void logout(com.codename1.backend.HttpServer.Request request,
                           Authentication authentication) {
            com.codename1.backend.HttpSession s = request.getSession(false);
            if (s != null) {
                sessions.removeSessionInformation(s.getId());
            }
        }
    }

    /// The choices that follow [SessionManagementConfigurer#maximumSessions].
    public final class ConcurrencyControlConfigurer {
        private ConcurrencyControlConfigurer() {
        }

        /// Refuses a sign-in past the limit, instead of expiring the oldest
        /// session. False unless set, as in Spring.
        public ConcurrencyControlConfigurer maxSessionsPreventsLogin(boolean prevents) {
            preventsLogin = prevents;
            return this;
        }

        /// Where an expired session's next request is redirected; without one it
        /// is answered 401 with an explanation.
        public ConcurrencyControlConfigurer expiredUrl(String url) {
            expiredUrl = url;
            return this;
        }

        /// The registry to count sessions in, to list or expire them from
        /// application code; one is made otherwise.
        public ConcurrencyControlConfigurer sessionRegistry(SessionRegistry sessionRegistry) {
            registry = sessionRegistry;
            return this;
        }

        /// Back to the session settings.
        public SessionManagementConfigurer and() {
            return SessionManagementConfigurer.this;
        }
    }

    /// The choices for [SessionManagementConfigurer#sessionFixation].
    public final class SessionFixationConfigurer {
        private SessionFixationConfigurer() {
        }

        /// Gives the session a new id and keeps its attributes. The default.
        public SessionManagementConfigurer changeSessionId() {
            fixation = SessionAuthentication.CHANGE_SESSION_ID;
            return SessionManagementConfigurer.this;
        }

        /// The same as [#changeSessionId] here: the attributes move to a new id.
        public SessionManagementConfigurer migrateSession() {
            fixation = SessionAuthentication.CHANGE_SESSION_ID;
            return SessionManagementConfigurer.this;
        }

        /// Ends the session and starts an empty one.
        public SessionManagementConfigurer newSession() {
            fixation = SessionAuthentication.NEW_SESSION;
            return SessionManagementConfigurer.this;
        }

        /// Leaves the session as it is. A client that was handed its session id
        /// by somebody else stays on it after signing in.
        public SessionManagementConfigurer none() {
            fixation = SessionAuthentication.NONE;
            return SessionManagementConfigurer.this;
        }
    }
}
