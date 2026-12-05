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
package com.codename1.backend.security.oauth2.server.resource;

import com.codename1.backend.Base64;
import com.codename1.backend.Json;
import com.codename1.backend.security.AuthenticationServiceException;
import com.codename1.backend.security.Clock;
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.security.crypto.JwkSet;
import com.codename1.backend.security.oauth2.client.credentials.TokenEndpoint;
import com.codename1.backend.security.oauth2.core.OAuth2Parameters;
import com.codename1.backend.security.oauth2.jose.jws.SignatureAlgorithm;
import com.codename1.backend.security.oauth2.jwt.DefaultJwtEncoder;
import com.codename1.backend.security.oauth2.jwt.JwsHeader;
import com.codename1.backend.security.oauth2.jwt.JwtClaimsSet;
import com.codename1.backend.security.oauth2.jwt.JwtEncoderParameters;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Introspects tokens at an authorization server's RFC 7662 endpoint, as a
/// client of it: with a secret (`client_secret_basic`) or with a JWT signed
/// by a private key (`private_key_jwt`).
///
/// ```java
/// http.oauth2ResourceServer(rs -> rs.opaqueToken(o -> o
///         .introspectionUri("https://auth.example.com/oauth2/introspect")
///         .introspectionClientCredentials("orders-api", secret)));
/// ```
///
/// Every request with a token costs a call to the endpoint unless answers are
/// cached with [#setCacheSeconds]. A cached answer outlives a revocation by
/// up to that long, which is the trade being made; it never outlives the
/// token's own `exp`.
public final class RemoteOpaqueTokenIntrospector implements OpaqueTokenIntrospector {
    private static final int MAX_CACHED = 10000;

    private final String uri;
    private final String clientId;
    private final String clientSecret;
    private final Jwk privateKey;
    private final DefaultJwtEncoder encoder;
    private TokenEndpoint.Transport transport = TokenEndpoint.WEB;
    private Clock clock = Clock.SYSTEM;
    private long cacheMillis;
    // token hash -> {claims, cached until}
    private final Map<String, Object[]> cache = new LinkedHashMap<String, Object[]>();

    /// Authenticates to the endpoint with HTTP Basic.
    public RemoteOpaqueTokenIntrospector(String introspectionUri, String clientId, String clientSecret) {
        this(introspectionUri, clientId, clientSecret, null);
        if (clientSecret == null) {
            throw new IllegalArgumentException("A client secret is required");
        }
    }

    private RemoteOpaqueTokenIntrospector(String uri, String clientId, String clientSecret, Jwk privateKey) {
        if (uri == null || uri.length() == 0 || clientId == null || clientId.length() == 0) {
            throw new IllegalArgumentException("The introspection URI and a client id are required");
        }
        this.uri = uri;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.privateKey = privateKey;
        this.encoder = privateKey == null ? null : new DefaultJwtEncoder(JwkSet.of(privateKey));
    }

    /// Authenticates to the endpoint with `private_key_jwt`: each call signs
    /// a fresh assertion addressed to the endpoint.
    public static RemoteOpaqueTokenIntrospector withPrivateKeyJwt(String introspectionUri, String clientId,
                                                                  Jwk privateKey) {
        if (privateKey == null || !privateKey.isPrivate()) {
            throw new IllegalArgumentException("An assertion is signed with a private key");
        }
        algorithmFor(privateKey);
        return new RemoteOpaqueTokenIntrospector(introspectionUri, clientId, null, privateKey);
    }

    /// Where the requests go; [TokenEndpoint#WEB] unless set.
    public void setTransport(TokenEndpoint.Transport transport) {
        if (transport == null) {
            throw new IllegalArgumentException("transport cannot be null");
        }
        this.transport = transport;
    }

    public synchronized void setClock(Clock clock) {
        if (clock == null) {
            throw new IllegalArgumentException("clock cannot be null");
        }
        this.clock = clock;
    }

    /// How long an active answer is reused; 0, the default, asks every time.
    public synchronized void setCacheSeconds(long seconds) {
        if (seconds < 0) {
            throw new IllegalArgumentException("The cache period cannot be negative");
        }
        this.cacheMillis = seconds * 1000L;
        cache.clear();
    }

    @Override
    public Map<String, Object> introspect(String token) {
        if (token == null || token.length() == 0) {
            throw new InvalidBearerTokenException("No token was given");
        }
        String key = OAuth2Parameters.sha256(token);
        long now;
        synchronized (this) {
            now = clock.currentTimeMillis();
            Object[] hit = cache.get(key);
            if (hit != null) {
                if (((Long) hit[1]).longValue() > now) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> claims = (Map<String, Object>) hit[0];
                    return claims;
                }
                cache.remove(key);
            }
        }
        Map<String, Object> claims = ask(token, now);
        synchronized (this) {
            if (cacheMillis > 0) {
                long until = now + cacheMillis;
                Object exp = claims.get("exp");
                if (exp instanceof Number) {
                    until = Math.min(until, ((Number) exp).longValue() * 1000L);
                }
                if (cache.size() >= MAX_CACHED) {
                    cache.remove(cache.keySet().iterator().next());
                }
                cache.put(key, new Object[] {claims, Long.valueOf(until)});
            }
        }
        return claims;
    }

    private Map<String, Object> ask(String token, long now) {
        List<String> headers = new ArrayList<String>();
        headers.add("Content-Type: application/x-www-form-urlencoded");
        headers.add("Accept: application/json");
        StringBuilder form = new StringBuilder("token=").append(OAuth2Parameters.encode(token))
                .append("&token_type_hint=access_token");
        if (privateKey == null) {
            headers.add("Authorization: Basic " + Base64.encode(OAuth2Parameters.utf8(
                    OAuth2Parameters.encode(clientId) + ":" + OAuth2Parameters.encode(clientSecret))));
        } else {
            form.append("&client_assertion_type=")
                    .append(OAuth2Parameters.encode("urn:ietf:params:oauth:client-assertion-type:jwt-bearer"))
                    .append("&client_assertion=").append(assertion(now / 1000L));
        }
        TokenEndpoint.Response response;
        try {
            response = transport.post(uri, headers, form.toString());
        } catch (IOException err) {
            throw new AuthenticationServiceException("The introspection endpoint could not be reached: "
                    + err.getMessage(), err);
        }
        if (response.getStatus() != 200) {
            throw new AuthenticationServiceException("The introspection endpoint answered "
                    + response.getStatus());
        }
        Map parsed;
        try {
            parsed = Json.parseObject(response.getBody());
        } catch (IOException err) {
            throw new AuthenticationServiceException("The introspection endpoint did not answer JSON", err);
        }
        if (!Boolean.TRUE.equals(parsed.get("active"))) {
            throw new InvalidBearerTokenException("The token is not active");
        }
        // A refresh token introspects as active too (RFC 7662), and is no
        // access token: sent as one, it would be accepted with the grant's
        // scopes and without the key its binding asks for.
        if ("refresh_token".equals(parsed.get("token_type"))) {
            throw new InvalidBearerTokenException("The token is a refresh token");
        }
        // The answer's aud is not checked against this server, as Spring's
        // opaque introspector does not: an authorization server that issues
        // resource-scoped tokens answers introspection only for its own
        // resource servers (introspectAnyToken is per caller).
        Object exp = parsed.get("exp");
        if (exp instanceof Number && ((Number) exp).longValue() * 1000L <= now) {
            throw new InvalidBearerTokenException("The token has expired");
        }
        Map<String, Object> claims = new LinkedHashMap<String, Object>();
        for (Object entry : parsed.entrySet()) {
            Map.Entry e = (Map.Entry) entry;
            if (!"active".equals(e.getKey())) {
                claims.put(String.valueOf(e.getKey()), e.getValue());
            }
        }
        return claims;
    }

    private String assertion(long nowSeconds) {
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(clientId).subject(clientId).audience(uri)
                .issuedAt(nowSeconds).expiresAt(nowSeconds + 60).id(OAuth2Parameters.random(16)).build();
        JwsHeader.Builder header = JwsHeader.with(algorithmFor(privateKey));
        if (privateKey.getKeyId() != null) {
            header.keyId(privateKey.getKeyId());
        }
        return encoder.encode(JwtEncoderParameters.from(header.build(), claims)).getTokenValue();
    }

    private static SignatureAlgorithm algorithmFor(Jwk key) {
        if ("RSA".equals(key.getKeyType())) {
            return SignatureAlgorithm.RS256;
        }
        if ("EC".equals(key.getKeyType()) && "P-256".equals(key.getCurve())) {
            return SignatureAlgorithm.ES256;
        }
        if ("EC".equals(key.getKeyType()) && "P-384".equals(key.getCurve())) {
            return SignatureAlgorithm.ES384;
        }
        throw new IllegalArgumentException("An assertion is signed with an RSA, P-256 or P-384 key");
    }
}
