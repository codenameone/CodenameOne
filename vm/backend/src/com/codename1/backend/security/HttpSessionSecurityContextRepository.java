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
import com.codename1.backend.security.core.userdetails.User;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Keeps who is signed in in the HTTP session, under
/// [#SPRING_SECURITY_CONTEXT_KEY].
///
/// What is stored is a map of plain values -- the name, the authorities, whether
/// the authentication is trusted, and its details when they are plain values
/// too -- rather than the [Authentication] itself. The database session store
/// keeps what JSON can write and hands it to whichever server takes the
/// client's next request, so an object would not survive the trip, and a
/// server whose sessions are in memory behaves the same way so that moving
/// to the database changes nothing.
///
/// The consequence: on a later request the principal is a
/// [User] rebuilt from the name and authorities, with no password, not the
/// object the user store returned at sign-in.
///
/// A way of signing in whose authentication is a kind of its own -- a user of
/// another identity provider, a passkey -- keeps that kind through an
/// [AuthenticationCodec], which its configurer registers with
/// [HttpSecurity#authenticationCodec]; see there. A subclass that needs
/// something else again overrides [#toMap] and [#fromMap].
public class HttpSessionSecurityContextRepository implements SecurityContextRepository {
    /// The session attribute the context is stored under.
    public static final String SPRING_SECURITY_CONTEXT_KEY = "SPRING_SECURITY_CONTEXT";

    private boolean allowSessionCreation = true;
    private final List<AuthenticationCodec> codecs = new ArrayList<AuthenticationCodec>();

    /// Adds a codec; see [AuthenticationCodec]. One of a kind that is here
    /// already replaces it.
    public void addAuthenticationCodec(AuthenticationCodec codec) {
        if (codec == null || codec.getKind() == null || codec.getKind().length() == 0) {
            throw new IllegalArgumentException("A codec needs a kind");
        }
        for (int iter = 0 ; iter < codecs.size() ; iter++) {
            if (codecs.get(iter).getKind().equals(codec.getKind())) {
                codecs.set(iter, codec);
                return;
            }
        }
        codecs.add(codec);
    }

    /// Whether saving may start a session; true unless changed. A chain with
    /// [SessionCreationPolicy#NEVER] turns it off.
    public void setAllowSessionCreation(boolean allowSessionCreation) {
        this.allowSessionCreation = allowSessionCreation;
    }

    @Override
    public SecurityContext loadContext(HttpServer.Request request) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        HttpSession session = request.getSession(false);
        if (session == null) {
            return context;
        }
        Object stored = session.getAttribute(SPRING_SECURITY_CONTEXT_KEY);
        if (stored instanceof Map) {
            context.setAuthentication(fromMap((Map) stored));
            SecurityExchange exchange = SecurityExchange.of(request);
            if (exchange != null) {
                exchange.setAttribute(SecurityExchange.SESSION_AUTHENTICATION, context.getAuthentication());
            }
        }
        return context;
    }

    @Override
    public void saveContext(SecurityContext context, HttpServer.Request request) {
        Authentication authentication = context == null ? null : context.getAuthentication();
        if (authentication == null || authentication instanceof AnonymousAuthenticationToken) {
            HttpSession session = request.getSession(false);
            if (session != null && session.getAttribute(SPRING_SECURITY_CONTEXT_KEY) != null) {
                session.removeAttribute(SPRING_SECURITY_CONTEXT_KEY);
            }
            return;
        }
        HttpSession session = request.getSession(allowSessionCreation);
        if (session != null) {
            // Only a CHANGED context is written, as Spring's repository does. Setting
            // the same value marks the session dirty, and on the database store
            // that was a write and a version bump on every authenticated request:
            // concurrent requests on one session then raced the optimistic save
            // until one gave up with a 500 ("other requests kept changing it").
            Object stored = toMap(authentication);
            if (!stored.equals(session.getAttribute(SPRING_SECURITY_CONTEXT_KEY))) {
                session.setAttribute(SPRING_SECURITY_CONTEXT_KEY, stored);
            }
        }
    }

    @Override
    public boolean containsContext(HttpServer.Request request) {
        HttpSession session = request.getSession(false);
        return session != null && session.getAttribute(SPRING_SECURITY_CONTEXT_KEY) != null;
    }

    /// `authentication` as the plain values a session store can keep.
    protected Map<String, Object> toMap(Authentication authentication) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("name", authentication.getName());
        List<String> authorities = new ArrayList<String>();
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            authorities.add(authority.getAuthority());
        }
        out.put("authorities", authorities);
        out.put("authenticated", Boolean.valueOf(authentication.isAuthenticated()));
        if (authentication instanceof RememberMeAuthenticationToken) {
            // A session that started from a remember-me cookie stays one that
            // did, on every later request: what asks for a full sign-in must
            // keep refusing it.
            out.put("rememberMe", Boolean.TRUE);
        }
        Object details = authentication.getDetails();
        if (isPlain(details, 0)) {
            out.put("details", details);
        }
        for (AuthenticationCodec codec : codecs) {
            Map<String, Object> kept = codec.encode(authentication);
            if (kept != null) {
                // Something a session cannot store would be lost on the way to
                // another server and not on this one; kept nowhere instead.
                if (isPlain(kept, 0)) {
                    out.put("kind", codec.getKind());
                    out.put("data", kept);
                }
                break;
            }
        }
        return out;
    }

    /// The authentication [#toMap] stored, or null when `stored` is not one.
    protected Authentication fromMap(Map stored) {
        Object name = stored.get("name");
        if (!(name instanceof String) || ((String) name).length() == 0) {
            return null;
        }
        List<GrantedAuthority> authorities = new ArrayList<GrantedAuthority>();
        Object listed = stored.get("authorities");
        if (listed instanceof List) {
            for (Object authority : (List) listed) {
                if (authority instanceof String && ((String) authority).length() > 0) {
                    authorities.add(new SimpleGrantedAuthority((String) authority));
                }
            }
        }
        if (!Boolean.TRUE.equals(stored.get("authenticated"))) {
            return null;
        }
        Object kind = stored.get("kind");
        Object data = stored.get("data");
        if (kind instanceof String && data instanceof Map) {
            for (AuthenticationCodec codec : codecs) {
                if (codec.getKind().equals(kind)) {
                    Authentication made = codec.decode((String) name, authorities, (Map) data);
                    if (made != null && made.isAuthenticated()) {
                        if (made instanceof AbstractAuthenticationToken) {
                            ((AbstractAuthenticationToken) made).setDetails(stored.get("details"));
                        }
                        return made;
                    }
                    break;
                }
            }
            // A kind this chain has no codec for -- the session was written by
            // another chain, or by a build that had one -- is still a user.
        }
        User user = new User((String) name, "", authorities);
        if (Boolean.TRUE.equals(stored.get("rememberMe"))) {
            RememberMeAuthenticationToken remembered = new RememberMeAuthenticationToken(
                    "session", user, authorities);
            remembered.setDetails(stored.get("details"));
            return remembered;
        }
        UsernamePasswordAuthenticationToken token = UsernamePasswordAuthenticationToken
                .authenticated(user, null, authorities);
        token.setDetails(stored.get("details"));
        return token;
    }

    /// Whether `value` is something JSON can write and read back unchanged.
    private static boolean isPlain(Object value, int depth) {
        if (value == null || depth > 12) {
            return false;
        }
        if (value instanceof String || value instanceof Boolean || value instanceof Long
                || value instanceof Integer || value instanceof Double) {
            return true;
        }
        if (value instanceof Map) {
            for (Object entry : ((Map) value).entrySet()) {
                Map.Entry e = (Map.Entry) entry;
                if (!(e.getKey() instanceof String) || !isPlain(e.getValue(), depth + 1)) {
                    return false;
                }
            }
            return true;
        }
        if (value instanceof List) {
            for (Object element : (List) value) {
                if (!isPlain(element, depth + 1)) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }
}
