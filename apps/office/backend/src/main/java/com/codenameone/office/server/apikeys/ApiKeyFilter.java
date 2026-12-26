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
package com.codenameone.office.server.apikeys;

import com.codename1.backend.HttpServer;
import com.codename1.backend.security.FilterChain;
import com.codename1.backend.security.SecurityFilter;
import com.codename1.backend.security.SecurityContext;
import com.codename1.backend.security.SecurityContextHolder;
import com.codename1.backend.security.ratelimit.RateLimiter;

/// Signs a request in with the API key it carries and holds it to the key's
/// scopes, document restriction and rate.
///
/// It runs in a security chain of its own that matches only requests presenting a
/// key ([#presents]), so a `cn1o_` bearer value never reaches the token decoder.
/// Scope by route: reading documents needs `documents:read`, changing them
/// `documents:write`, workflows `workflows`, anything else under `/api` `admin`.
/// Key management is never open to a key. GraphQL checks scopes per field.
public final class ApiKeyFilter implements SecurityFilter {
    private final ApiKeys keys;
    private final RateLimiter limiter;

    public ApiKeyFilter(ApiKeys keys, RateLimiter limiter) {
        this.keys = keys;
        this.limiter = limiter;
    }

    /// Whether `request` presents an API key, in `X-API-Key` or as a `cn1o_` bearer.
    public static boolean presents(HttpServer.Request request) {
        return presented(request) != null;
    }

    static String presented(HttpServer.Request request) {
        String header = request.getHeader("X-API-Key");
        if (header != null && header.trim().length() > 0) {
            return header.trim();
        }
        String auth = request.getHeader("Authorization");
        if (auth != null && auth.length() > 7 && auth.regionMatches(true, 0, "Bearer ", 0, 7)) {
            String value = auth.substring(7).trim();
            if (value.startsWith(ApiKeys.PREFIX)) {
                return value;
            }
        }
        return null;
    }

    @Override
    public HttpServer.Response doFilter(HttpServer.Request request, FilterChain chain)
            throws Exception {
        OfficeApiKey key = keys.authenticate(presented(request));
        if (key == null) {
            SecurityContextHolder.clearContext();
            return error(401, "The API key is not valid");
        }
        if (!limiter.tryAcquire(key.getId())) {
            keys.throttled(key);
            HttpServer.Response r = error(429, "Too many requests for this API key");
            r.header("Retry-After", String.valueOf(Math.max(1, limiter.retryAfterSeconds(key.getId()))));
            return r;
        }
        String path = request.getTarget();
        int q = path.indexOf('?');
        if (q >= 0) {
            path = path.substring(0, q);
        }
        String need = scopeFor(request.getMethod(), path);
        if (need == null || !hasScope(key.getScopes(), need)) {
            return error(403, need == null ? "API keys cannot do this: sign in instead"
                    : "This API key lacks the " + need + " scope");
        }
        String only = key.getDocumentId();
        if (only.length() > 0 && !"/api/graphql".equals(path)
                && !under(path, "/api/documents/" + only)) {
            return error(403, "This API key is limited to one document");
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(ApiKeys.token(key));
        SecurityContextHolder.setContext(context);
        return chain.doFilter(request);
    }

    /// The scope `method` on `path` needs, or null when no key may call it.
    ///
    /// Matching by prefix is sound only because the server hands over one spelling per path:
    /// it answers 400 to a doubled slash, a dot segment or a backslash before any filter runs,
    /// and decodes an escaped letter (`/api/%61pikeys`) before `getTarget`. ApiKeysTest's
    /// `aPathSpelledAroundAPrefixIsRefused` holds that, so a change there cannot let such a
    /// spelling fall through to the admin scope unnoticed.
    static String scopeFor(String method, String path) {
        // nor delete the account they belong to: that takes the person, signed in
        if (under(path, "/api/apikeys") || under(path, "/api/account")) {
            return null;
        }
        // support chat is a person talking to people; a script has nothing to say there
        if (under(path, "/api/support")) {
            return null;
        }
        if ("/api/graphql".equals(path)) {
            return "";
        }
        if (under(path, "/api/documents") || under(path, "/api/trash")) {
            return "GET".equals(method) ? ApiKeys.DOCUMENTS_READ : ApiKeys.DOCUMENTS_WRITE;
        }
        if (under(path, "/api/workflows") || under(path, "/api/workflow")) {
            return ApiKeys.WORKFLOWS;
        }
        return ApiKeys.ADMIN;
    }

    private static boolean hasScope(String scopes, String need) {
        if (need.length() == 0) {
            return true;
        }
        String padded = " " + scopes + " ";
        return padded.indexOf(" " + need + " ") >= 0;
    }

    private static boolean under(String path, String prefix) {
        return path.equals(prefix) || path.startsWith(prefix + "/");
    }

    private static HttpServer.Response error(int status, String message) {
        StringBuilder b = new StringBuilder("{\"error\":\"");
        b.append(message).append("\"}");
        return HttpServer.Response.json(status, b.toString());
    }
}
