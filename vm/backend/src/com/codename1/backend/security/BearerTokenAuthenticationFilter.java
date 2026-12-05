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

import com.codename1.backend.Crypto;
import com.codename1.backend.Base64Url;
import com.codename1.backend.HttpServer;
import com.codename1.backend.security.oauth2.core.OAuth2AuthenticationException;
import com.codename1.backend.security.oauth2.jwt.DPoPProofVerifier;
import com.codename1.backend.security.oauth2.jwt.JwtException;
import com.codename1.backend.security.oauth2.server.resource.BearerTokenAuthentication;
import com.codename1.backend.security.oauth2.server.resource.BearerTokenAuthenticationToken;
import com.codename1.backend.security.oauth2.server.resource.JwtAuthenticationToken;
import java.util.Map;
import com.codename1.backend.security.oauth2.server.resource.BearerTokenResolver;
import com.codename1.backend.security.oauth2.server.resource.DefaultBearerTokenResolver;

/// Authenticates a request from its bearer token.
///
/// The token is checked on every request that carries one and nothing is kept:
/// no session is started and the authentication is not stored. A request
/// without a token passes through untouched, for the rules further on to
/// judge. One whose token is refused is answered at once -- 401 with the reason
/// in `WWW-Authenticate` -- and never reaches the application.
public final class BearerTokenAuthenticationFilter implements SecurityFilter {

    private final AuthenticationManagerResolver managers;
    private final BearerTokenResolver resolver;
    private final AuthenticationEntryPoint entryPoint;
    private final DPoPProofVerifier proofs = new DPoPProofVerifier(Clock.SYSTEM, null);

    BearerTokenAuthenticationFilter(AuthenticationManagerResolver managers,
                                    BearerTokenResolver resolver,
                                    AuthenticationEntryPoint entryPoint) {
        this.managers = managers;
        this.resolver = resolver;
        this.entryPoint = entryPoint;
    }

    @Override
    public HttpServer.Response doFilter(HttpServer.Request request, FilterChain chain)
            throws Exception {
        SecurityExchange exchange = SecurityExchange.of(request);
        if (exchange != null && exchange.getAttribute(SecurityExchange.BEARER_CLAIMED) != null) {
            return chain.doFilter(request);
        }
        String token;
        try {
            token = resolver.resolve(request);
        } catch (OAuth2AuthenticationException invalid) {
            return entryPoint.commence(request, invalid);
        }
        if (token == null) {
            return chain.doFilter(request);
        }
        try {
            AuthenticationManager manager = managers.resolve(request);
            Authentication result = manager == null ? null
                    : manager.authenticate(new BearerTokenAuthenticationToken(token));
            if (result == null) {
                throw new AuthenticationServiceException("Nothing authenticated the bearer token");
            }
            checkBinding(request, token, result);
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(result);
            SecurityContextHolder.setContext(context);
        } catch (AuthenticationServiceException broken) {
            // The token could not be judged: this server's failure, or its
            // issuer's. Not a 401 -- the caller's token may be perfectly good,
            // and a client told otherwise throws it away.
            SecurityContextHolder.clearContext();
            return Responses.status(500, "Internal Server Error");
        } catch (AuthenticationException refused) {
            SecurityContextHolder.clearContext();
            return entryPoint.commence(request, refused);
        }
        return chain.doFilter(request);
    }

    /// A token bound to a key (`cnf.jkt`, RFC 9449) is accepted only with
    /// the DPoP scheme and a proof signed by that key for this request; a
    /// token sent with the DPoP scheme must be bound. Without this check, a
    /// stolen bound token would work as a plain bearer token.
    private void checkBinding(HttpServer.Request request, String token, Authentication result) {
        Map<String, Object> attributes = result instanceof JwtAuthenticationToken
                ? ((JwtAuthenticationToken) result).getTokenAttributes()
                : result instanceof BearerTokenAuthentication
                ? ((BearerTokenAuthentication) result).getTokenAttributes() : null;
        Object cnf = attributes == null ? null : attributes.get("cnf");
        Object jkt = cnf instanceof Map ? ((Map) cnf).get("jkt") : null;
        Object x5t = cnf instanceof Map ? ((Map) cnf).get("x5t#S256") : null;
        if (x5t != null) {
            // RFC 8705 section 3: a token bound to a certificate is good only
            // on a connection authenticated with that certificate.
            byte[] presented = request.getPeerCertificate();
            if (presented == null || !x5t.equals(Base64Url.encode(Crypto.sha256(presented)))) {
                throw new BadCredentialsException(
                        "The token is bound to a TLS client certificate this request did not present");
            }
        }
        String authorization = request.getHeader(resolver instanceof DefaultBearerTokenResolver
                ? ((DefaultBearerTokenResolver) resolver).getBearerTokenHeaderName() : "Authorization");
        boolean dpopScheme = authorization != null
                && authorization.trim().regionMatches(true, 0, "DPoP ", 0, 5);
        if (jkt == null) {
            if (dpopScheme) {
                throw new BadCredentialsException("The DPoP scheme needs a token bound to a key");
            }
            return;
        }
        if (!dpopScheme) {
            throw new BadCredentialsException("The token is bound to a key: send it with DPoP");
        }
        // The address the request was made to, as Spring's DPoP check builds
        // it. A proof replayed at another resource server under a forged
        // Host still carries an ath for a token minted for this one, whose
        // audience that server checks.
        String host = request.getHeader("Host");
        String target = request.getTarget();
        int query = target.indexOf('?');
        String uri = (request.isSecure() ? "https://" : "http://") + host
                + (query < 0 ? target : target.substring(0, query));
        String thumbprint;
        try {
            thumbprint = proofs.verify(request.getHeader("DPoP"), request.getMethod(), uri, token);
        } catch (JwtException bad) {
            throw new BadCredentialsException(bad.getMessage(), bad);
        }
        if (!jkt.equals(thumbprint)) {
            throw new BadCredentialsException("The DPoP proof is signed by another key");
        }
    }
}
