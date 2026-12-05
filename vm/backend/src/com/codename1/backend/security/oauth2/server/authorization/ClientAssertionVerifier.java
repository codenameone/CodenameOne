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
package com.codename1.backend.security.oauth2.server.authorization;

import com.codename1.backend.Base64Url;
import com.codename1.backend.Json;
import com.codename1.backend.security.Clock;
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.security.crypto.JwkSet;
import com.codename1.backend.security.crypto.JwkSource;
import com.codename1.backend.security.oauth2.core.OAuth2Parameters;
import com.codename1.backend.security.oauth2.core.OAuth2TokenValidator;
import com.codename1.backend.security.oauth2.core.OAuth2TokenValidatorResult;
import com.codename1.backend.security.oauth2.jose.jws.JwsAlgorithm;
import com.codename1.backend.security.oauth2.jose.jws.SignatureAlgorithm;
import com.codename1.backend.security.oauth2.jwt.DefaultJwtDecoder;
import com.codename1.backend.security.oauth2.jwt.Jwt;
import com.codename1.backend.security.oauth2.jwt.JwtException;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Proves a client by the JWT it signed with its private key, RFC 7523
/// section 2.2: the `client_assertion` of a `private_key_jwt` client.
///
/// The assertion must be signed by one of the public keys registered for the
/// client ([ClientSettings#getJwks] or [ClientSettings#getJwkSetUrl]), name
/// the client as both `iss` and `sub`, name this server in `aud`, expire, and
/// carry a `jti` never accepted before. Its lifetime is capped, so the record
/// of the `jti` that blocks a replay need only be kept that long.
///
/// `client_secret_jwt` (an assertion signed with HMAC over the client
/// secret) is deliberately not supported: client secrets are stored as
/// password hashes, and an HMAC can only be checked by a server that holds
/// the secret itself.
final class ClientAssertionVerifier {
    /// The `client_assertion_type` of a JWT assertion.
    static final String JWT_BEARER = "urn:ietf:params:oauth:client-assertion-type:jwt-bearer";

    private static final long SKEW_SECONDS = 60;
    private static final long MAX_LIFETIME_SECONDS = 300;
    private static final int MAX_JTI = 256;
    private static final int MAX_REMOTE_SETS = 256;
    private static final JwsAlgorithm[] DEFAULT_ALGORITHMS = {SignatureAlgorithm.RS256,
        SignatureAlgorithm.PS256, SignatureAlgorithm.ES256, SignatureAlgorithm.ES384};

    private final OAuth2AuthorizationService store;
    private final Clock clock;
    private final Map<String, JwkSource> remote = new RecentSets();

    ClientAssertionVerifier(OAuth2AuthorizationService store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    /// The `sub` an assertion claims, read before anything about it is
    /// verified, to find the client whose keys verify it; null when it is not
    /// a JWT naming one.
    static String claimedClient(String assertion) {
        if (assertion == null || assertion.length() > 16384) {
            return null;
        }
        int first = assertion.indexOf('.');
        int second = first < 0 ? -1 : assertion.indexOf('.', first + 1);
        if (first <= 0 || second <= first + 1) {
            return null;
        }
        byte[] payload = Base64Url.decode(assertion.substring(first + 1, second));
        if (payload == null) {
            return null;
        }
        try {
            Object sub = Json.parseObject(OAuth2Parameters.string(payload)).get("sub");
            return sub instanceof String ? (String) sub : null;
        } catch (IOException err) {
            return null;
        } catch (RuntimeException err) {
            return null;
        }
    }

    /// Whether `assertion` proves `client`.
    ///
    /// @param audiences the addresses that identify this server, any one of
    /// which `aud` may name: the issuer, the token endpoint, and the endpoint
    /// the request was made to
    boolean verify(RegisteredClient client, String assertion, List<String> audiences) {
        JwkSource keys = keysOf(client);
        if (keys == null) {
            return false;
        }
        SignatureAlgorithm only = client.getClientSettings().getTokenEndpointAuthenticationSigningAlgorithm();
        DefaultJwtDecoder decoder = DefaultJwtDecoder.withJwkSource(keys).jwsAlgorithms(
                only != null ? new JwsAlgorithm[] {only} : DEFAULT_ALGORITHMS).build();
        // The claims are judged below against this server's clock; the
        // decoder's own validator would read the machine's.
        decoder.setJwtValidator(AcceptAll.INSTANCE);
        Jwt jwt;
        try {
            jwt = decoder.decode(assertion);
        } catch (JwtException err) {
            return false;
        }
        String id = client.getClientId();
        if (!id.equals(jwt.getIssuer()) || !id.equals(jwt.getSubject())) {
            return false;
        }
        // Never null: a token with no aud has an empty list.
        boolean named = false;
        for (String one : jwt.getAudience()) {
            if (audiences.contains(one)) {
                named = true;
                break;
            }
        }
        if (!named) {
            return false;
        }
        long now = clock.currentTimeMillis() / 1000L;
        Long exp = jwt.getExpiresAt();
        if (exp == null || exp.longValue() < now - SKEW_SECONDS
                || exp.longValue() > now + MAX_LIFETIME_SECONDS + SKEW_SECONDS) {
            return false;
        }
        Long nbf = jwt.getNotBefore();
        if (nbf != null && nbf.longValue() > now + SKEW_SECONDS) {
            return false;
        }
        Long iat = jwt.getIssuedAt();
        if (iat != null && iat.longValue() > now + SKEW_SECONDS) {
            return false;
        }
        String jti = jwt.getId();
        if (jti == null || jti.length() == 0 || jti.length() > MAX_JTI) {
            return false;
        }
        // Last, once everything else holds, so that a forged or stale
        // assertion cannot use up a jti the real client has yet to send.
        return store.claimOnce(OAuth2AuthorizationService.CLIENT_ASSERTION,
                OAuth2Parameters.sha256(id + ' ' + jti), (exp.longValue() + SKEW_SECONDS) * 1000L);
    }

    /// Whether `publicKey` (SubjectPublicKeyInfo DER) is one of the keys
    /// registered for `client`: how a self-signed TLS client certificate is
    /// matched to its client.
    boolean holdsKey(RegisteredClient client, byte[] publicKey) {
        JwkSource source = keysOf(client);
        if (source == null || publicKey == null) {
            return false;
        }
        try {
            String presented = Jwk.ofPublicKey(publicKey).getThumbprint();
            for (Jwk key : source.getKeys()) {
                if (presented.equals(key.getThumbprint())) {
                    return true;
                }
            }
        } catch (IOException unreadable) {
            return false;
        }
        return false;
    }

    private JwkSource keysOf(RegisteredClient client) {
        ClientSettings settings = client.getClientSettings();
        if (settings.getJwks() != null) {
            try {
                return JwkSet.parse(settings.getJwks());
            } catch (IOException err) {
                return null;
            }
        }
        String url = settings.getJwkSetUrl();
        RemoteClientKeys opener = settings.remoteKeys();
        if (url == null || opener == null) {
            return null;
        }
        synchronized (remote) {
            JwkSource set = remote.get(url);
            if (set == null) {
                set = opener.open(url, clock);
                remote.put(url, set);
            }
            return set;
        }
    }

    /// The JWK Sets of the clients most recently heard from, so that one
    /// server's set is fetched once and refreshed on its own schedule.
    private static final class RecentSets extends LinkedHashMap<String, JwkSource> {
        private static final long serialVersionUID = 1L;

        RecentSets() {
            super(16, 0.75f, true);
        }

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, JwkSource> eldest) {
            return size() > MAX_REMOTE_SETS;
        }
    }

    private static final class AcceptAll implements OAuth2TokenValidator<Jwt> {
        static final AcceptAll INSTANCE = new AcceptAll();

        @Override
        public OAuth2TokenValidatorResult validate(Jwt token) {
            return OAuth2TokenValidatorResult.success();
        }
    }
}
