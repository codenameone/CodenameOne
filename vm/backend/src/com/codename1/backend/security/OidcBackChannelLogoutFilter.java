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
import com.codename1.backend.security.oauth2.client.ClientRegistration;
import com.codename1.backend.security.oauth2.client.ClientRegistrationRepository;
import com.codename1.backend.security.oauth2.client.OAuth2AuthenticationToken;
import com.codename1.backend.security.oauth2.client.OidcUser;
import com.codename1.backend.security.oauth2.core.OAuth2Parameters;
import com.codename1.backend.security.oauth2.core.OAuth2TokenValidator;
import com.codename1.backend.security.oauth2.core.OAuth2TokenValidatorResult;
import com.codename1.backend.security.oauth2.jose.jws.JwsAlgorithm;
import com.codename1.backend.security.oauth2.jose.jws.SignatureAlgorithm;
import com.codename1.backend.security.oauth2.jwt.DefaultJwtDecoder;
import com.codename1.backend.security.oauth2.jwt.Jwt;
import com.codename1.backend.security.oauth2.jwt.JwtDecoder;
import com.codename1.backend.security.oauth2.jwt.JwtException;
import com.codename1.backend.security.oauth2.jwt.RemoteJwkSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// OpenID Connect Back-Channel Logout 1.0, at the relying party: receives
/// the provider's logout tokens at `<logoutUri><registrationId>`, and ends
/// each session they name.
///
/// The token arrives server to server, not in the user's browser, so the
/// session it names is not the request's. It is recorded instead, and a
/// session that signed in through that provider before the logout is
/// invalidated on its next request, before its security context is read.
/// The record is this process's: behind a load balancer, every node must
/// receive the logout, or share the sessions some other way.
final class OidcBackChannelLogoutFilter implements SecurityFilter {
    static final String SESSION_SID = "cn1.oidc.logout.sid";
    static final String SESSION_SUB = "cn1.oidc.logout.sub";
    static final String SESSION_AT = "cn1.oidc.logout.at";
    private static final String EVENT = "http://schemas.openid.net/event/backchannel-logout";
    // Longer than any session should live without signing in again.
    private static final long KEEP_MILLIS = 7L * 24 * 3600 * 1000;
    private static final int MAX_ENTRIES = 100000;
    private static final long SKEW_SECONDS = 300;

    private final ClientRegistrationRepository registrations;
    private final String prefix;
    private final Clock clock;
    // "<issuer> <sid>" or "<issuer> sub <sub>" to when it was logged out;
    // "jti <issuer> <jti>" to when it may be forgotten.
    private final LinkedHashMap<String, Long> logouts = new LinkedHashMap<String, Long>();
    private final Map<String, JwtDecoder> decoders = new HashMap<String, JwtDecoder>();

    OidcBackChannelLogoutFilter(ClientRegistrationRepository registrations, String prefix, Clock clock) {
        this.registrations = registrations;
        this.prefix = prefix;
        this.clock = clock;
    }

    @Override
    public HttpServer.Response doFilter(HttpServer.Request request, FilterChain chain) throws Exception {
        String path = SecurityExchange.path(request);
        if (path.startsWith(prefix) && "POST".equals(request.getMethod())) {
            return receive(request, path.substring(prefix.length()));
        }
        HttpSession session = request.getSession(false);
        if (session != null && loggedOut(session)) {
            session.invalidate();
            SecurityContextHolder.clearContext();
        }
        return chain.doFilter(request);
    }

    private boolean loggedOut(HttpSession session) {
        Object at = session.getAttribute(SESSION_AT);
        if (!(at instanceof Long)) {
            return false;
        }
        Long sid = logoutTime(session.getAttribute(SESSION_SID));
        Long sub = logoutTime(session.getAttribute(SESSION_SUB));
        long signedIn = ((Long) at).longValue();
        return (sid != null && sid.longValue() >= signedIn) || (sub != null && sub.longValue() >= signedIn);
    }

    private synchronized Long logoutTime(Object key) {
        return key instanceof String ? logouts.get(key) : null;
    }

    private HttpServer.Response receive(HttpServer.Request request, String registrationId) {
        ClientRegistration registration = registrations.findByRegistrationId(registrationId);
        String type = request.getHeader("Content-Type");
        String body = type != null && type.regionMatches(true, 0, "application/x-www-form-urlencoded", 0, 33)
                ? request.getBody() : null;
        String token;
        try {
            token = body == null ? null : OAuth2Parameters.parse(body).get("logout_token");
        } catch (RuntimeException malformed) {
            token = null;
        }
        if (registration == null || token == null || registration.getProviderDetails().getIssuerUri() == null
                || registration.getProviderDetails().getJwkSetUri() == null) {
            return refuse();
        }
        Jwt jwt;
        try {
            jwt = decoder(registration).decode(token);
        } catch (JwtException bad) {
            return refuse();
        }
        String issuer = registration.getProviderDetails().getIssuerUri();
        long now = clock.currentTimeMillis();
        List<String> audience = jwt.getAudience();
        Long iat = jwt.getIssuedAt();
        Long exp = jwt.getExpiresAt();
        Object events = jwt.getClaims().get("events");
        String sid = jwt.getClaimAsString("sid");
        String sub = jwt.getSubject();
        String jti = jwt.getId();
        if (!issuer.equals(jwt.getIssuer())
                || !audience.contains(registration.getClientId()) || iat == null
                || iat.longValue() * 1000L > now + SKEW_SECONDS * 1000L
                || iat.longValue() * 1000L < now - KEEP_MILLIS
                || (exp != null && exp.longValue() * 1000L + SKEW_SECONDS * 1000L <= now)
                || !(events instanceof Map) || !((Map) events).containsKey(EVENT)
                || jwt.getClaims().containsKey("nonce") || (sid == null && sub == null)
                || jti == null || !record(issuer, sid, sub, jti, now)) {
            return refuse();
        }
        Map<String, Object> headers = new LinkedHashMap<String, Object>();
        headers.put("Cache-Control", "no-store");
        return new HttpServer.Response(200, "text/plain; charset=utf-8", new byte[0], headers);
    }

    /// Records a logout, unless its jti was seen before.
    private synchronized boolean record(String issuer, String sid, String sub, String jti, long now) {
        Iterator<Map.Entry<String, Long>> oldest = logouts.entrySet().iterator();
        while (oldest.hasNext()) {
            Map.Entry<String, Long> entry = oldest.next();
            if (entry.getValue().longValue() > now - KEEP_MILLIS && logouts.size() < MAX_ENTRIES) {
                break;
            }
            oldest.remove();
        }
        String seen = "jti " + issuer + " " + jti;
        if (logouts.containsKey(seen)) {
            return false;
        }
        logouts.put(seen, Long.valueOf(now));
        // A sid names one session; only a token without one signs out every
        // session of the subject.
        if (sid != null) {
            logouts.put(issuer + " " + sid, Long.valueOf(now));
        } else {
            logouts.put(issuer + " sub " + sub, Long.valueOf(now));
        }
        return true;
    }

    private synchronized JwtDecoder decoder(ClientRegistration registration) {
        JwtDecoder decoder = decoders.get(registration.getRegistrationId());
        if (decoder == null) {
            DefaultJwtDecoder made = DefaultJwtDecoder.withJwkSource(
                    new RemoteJwkSet(registration.getProviderDetails().getJwkSetUri()))
                    .jwsAlgorithms(new JwsAlgorithm[] {SignatureAlgorithm.RS256, SignatureAlgorithm.ES256,
                        SignatureAlgorithm.PS256}).build();
            // Providers mark logout tokens logout+jwt, or JWT, or nothing.
            made.setAcceptedTypes(true, "logout+jwt", "JWT");
            made.setJwtValidator(new Checked());
            decoder = made;
            decoders.put(registration.getRegistrationId(), decoder);
        }
        return decoder;
    }

    private static HttpServer.Response refuse() {
        Map<String, Object> headers = new LinkedHashMap<String, Object>();
        headers.put("Cache-Control", "no-store");
        return new HttpServer.Response(400, "application/json", OAuth2Parameters.utf8(
                "{\"error\":\"invalid_request\"}"), headers);
    }

    /// The claims are checked by [#receive]: a logout token's rules are not
    /// an ID token's.
    private static final class Checked implements OAuth2TokenValidator<Jwt> {
        @Override
        public OAuth2TokenValidatorResult validate(Jwt token) {
            return OAuth2TokenValidatorResult.success();
        }
    }

    /// Notes, at each OpenID Connect sign-in, which provider session the
    /// local one belongs to.
    static final class SignIns implements SessionSignIn.Listener {
        private final Clock clock;

        SignIns(Clock clock) {
            this.clock = clock;
        }

        @Override
        public boolean requested(HttpServer.Request request) {
            return false;
        }

        @Override
        public void failure(HttpServer.Request request) {
            // A failed sign-in changes nothing a logout needs.
        }

        @Override
        public void success(HttpServer.Request request, Authentication authentication, boolean requested,
                boolean secondFactor) {
            HttpSession session = request.getSession(false);
            if (session == null || !(authentication instanceof OAuth2AuthenticationToken)
                    || !(((OAuth2AuthenticationToken) authentication).getPrincipal() instanceof OidcUser)) {
                return;
            }
            Jwt id = ((OidcUser) ((OAuth2AuthenticationToken) authentication).getPrincipal()).getIdToken();
            String issuer = id.getIssuer();
            if (issuer == null) {
                return;
            }
            String sid = id.getClaimAsString("sid");
            if (sid != null) {
                session.setAttribute(SESSION_SID, issuer + " " + sid);
            } else {
                session.removeAttribute(SESSION_SID);
            }
            session.setAttribute(SESSION_SUB, issuer + " sub " + id.getSubject());
            session.setAttribute(SESSION_AT, Long.valueOf(clock.currentTimeMillis()));
        }
    }
}
