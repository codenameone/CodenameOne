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
package com.codename1.backend.security.oauth2.jwt;

import com.codename1.backend.Base64Url;
import com.codename1.backend.Json;
import com.codename1.backend.security.Clock;
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.security.crypto.JwkSet;
import com.codename1.backend.security.oauth2.core.OAuth2Parameters;
import com.codename1.backend.security.oauth2.core.OAuth2TokenValidator;
import com.codename1.backend.security.oauth2.core.OAuth2TokenValidatorResult;
import com.codename1.backend.security.oauth2.jose.jws.JwsAlgorithm;
import com.codename1.backend.security.oauth2.jose.jws.SignatureAlgorithm;
import java.io.IOException;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/// Checks a DPoP proof (RFC 9449): a JWT the client signs, per request, with
/// the private half of the key its tokens are bound to. Both the
/// authorization server's token endpoint and a resource server use it.
///
/// A proof is accepted when its header says `typ` `dpop+jwt`, names an
/// asymmetric algorithm and carries a public `jwk` the signature verifies
/// with; its `htm` and `htu` are the request's method and URI; its `iat` is
/// within a minute of now; its `jti` has not been seen before; and, at a
/// resource server, its `ath` is the hash of the access token sent with it.
public final class DPoPProofVerifier {
    // The algorithms a proof may be signed with; the authorization server's
    // metadata lists the same names.
    private static final JwsAlgorithm[] ALGORITHMS = {SignatureAlgorithm.RS256, SignatureAlgorithm.PS256,
        SignatureAlgorithm.ES256, SignatureAlgorithm.ES384};
    private static final long WINDOW_SECONDS = 60;
    private static final int MAX_JTI = 256;
    private static final String[] PRIVATE_MEMBERS = {"d", "p", "q", "dp", "dq", "qi", "oth", "k"};

    /// Remembers which proofs were used.
    public interface ReplayCache {
        /// Records `jtiHash`, unless it is already recorded.
        ///
        /// @param expiresAt epoch milliseconds after which it may be forgotten
        /// @return true the first time a hash is offered
        boolean firstUse(String jtiHash, long expiresAt);
    }

    private final Clock clock;
    private final ReplayCache replay;

    /// @param replay where used proofs are remembered; null for a bounded
    /// in-memory cache, which is right for one process and wrong for several
    /// behind a load balancer
    public DPoPProofVerifier(Clock clock, ReplayCache replay) {
        this.clock = clock == null ? Clock.SYSTEM : clock;
        this.replay = replay == null ? new InMemoryReplayCache(this.clock) : replay;
    }

    /// Verifies `proof` and answers the thumbprint of the key it was signed
    /// with (its `jkt`).
    ///
    /// @param method the request's method
    /// @param uri the request's URI, without its query or fragment
    /// @param accessToken the token sent with the proof, which `ath` must
    /// hash; null at the token endpoint
    /// @throws BadJwtException when the proof is not acceptable
    public String verify(String proof, String method, String uri, String accessToken) {
        Proof checked = check(proof, method, uri, accessToken);
        if (!firstUse(checked)) {
            throw new BadJwtException("The DPoP proof was used before");
        }
        return checked.getThumbprint();
    }

    /// Verifies `proof` as [#verify] does but records nothing: the caller
    /// passes the answer to [#firstUse] once the request it came with has
    /// otherwise succeeded. An endpoint that anyone can reach with a proof
    /// of their own key (a token request from a public client) would
    /// otherwise let a flood of junk requests fill the replay cache, which
    /// refuses every proof once it is full of live ones.
    ///
    /// @throws BadJwtException when the proof is not acceptable
    public Proof check(String proof, String method, String uri, String accessToken) {
        if (proof == null || proof.length() == 0 || proof.length() > 8192) {
            throw new BadJwtException("A DPoP proof is required");
        }
        int dot = proof.indexOf('.');
        byte[] headerBytes = dot <= 0 ? null : Base64Url.decode(proof.substring(0, dot));
        Map header;
        try {
            header = headerBytes == null ? null : Json.parseObject(OAuth2Parameters.string(headerBytes));
        } catch (IOException err) {
            header = null;
        }
        if (header == null || !(header.get("jwk") instanceof Map)) {
            throw new BadJwtException("A DPoP proof carries its public key in a jwk header");
        }
        Map key = (Map) header.get("jwk");
        for (String member : PRIVATE_MEMBERS) {
            if (key.containsKey(member)) {
                throw new BadJwtException("A DPoP proof's jwk must be a public key");
            }
        }
        Jwk jwk;
        try {
            jwk = Jwk.parse(stringKeys(key));
        } catch (IOException | RuntimeException err) {
            throw new BadJwtException("A DPoP proof's jwk is not a usable key", err);
        }
        if (jwk.isPrivate() || jwk.getPublicKey() == null) {
            throw new BadJwtException("A DPoP proof's jwk must be a public key");
        }
        String thumbprint;
        try {
            thumbprint = jwk.getThumbprint();
        } catch (IllegalStateException secret) {
            throw new BadJwtException("A DPoP proof is signed with an asymmetric key", secret);
        }
        // The header's key verifies its own proof: what it proves is that the
        // sender holds the private half, which the token is bound to.
        DefaultJwtDecoder decoder = DefaultJwtDecoder.withJwkSource(JwkSet.of(jwk.withKeyId(header.get("kid") instanceof String ? (String) header.get("kid") : null)))
                .jwsAlgorithms(ALGORITHMS).build();
        decoder.setAcceptedTypes(false, "dpop+jwt");
        decoder.setJwtValidator(AcceptAll.INSTANCE);
        Jwt jwt;
        try {
            jwt = decoder.decode(proof);
        } catch (BadJwtException refused) {
            throw new BadJwtException("The DPoP proof is invalid: " + refused.getMessage(), refused);
        } catch (JwtException refused) {
            throw new BadJwtException("The DPoP proof could not be verified", refused);
        }
        if (method == null || !method.equals(jwt.getClaimAsString("htm"))) {
            throw new BadJwtException("The DPoP proof is for another method");
        }
        if (uri == null || !sameUri(uri, jwt.getClaimAsString("htu"))) {
            throw new BadJwtException("The DPoP proof is for another URI");
        }
        long now = clock.currentTimeMillis() / 1000L;
        Long issued = jwt.getIssuedAt();
        if (issued == null || issued.longValue() > now + WINDOW_SECONDS
                || issued.longValue() < now - WINDOW_SECONDS) {
            throw new BadJwtException("The DPoP proof was not made just now");
        }
        if (accessToken != null) {
            String ath = jwt.getClaimAsString("ath");
            if (ath == null || !OAuth2Parameters.equalsConstantTime(ath, OAuth2Parameters.sha256(accessToken))) {
                throw new BadJwtException("The DPoP proof is not for this access token");
            }
        }
        String jti = jwt.getId();
        if (jti == null || jti.length() == 0 || jti.length() > MAX_JTI) {
            throw new BadJwtException("The DPoP proof has no usable jti");
        }
        return new Proof(thumbprint, OAuth2Parameters.sha256(thumbprint + ':' + jti),
                (now + 2 * WINDOW_SECONDS) * 1000L);
    }

    /// Records a proof [#check] accepted.
    ///
    /// @return false when the proof was used before
    public boolean firstUse(Proof proof) {
        return replay.firstUse(proof.replayKey, proof.expiresAt);
    }

    /// A verified proof, not yet recorded as used.
    public static final class Proof {
        private final String thumbprint;
        private final String replayKey;
        private final long expiresAt;

        Proof(String thumbprint, String replayKey, long expiresAt) {
            this.thumbprint = thumbprint;
            this.replayKey = replayKey;
            this.expiresAt = expiresAt;
        }

        /// The thumbprint of the key the proof was signed with (its `jkt`).
        public String getThumbprint() {
            return thumbprint;
        }
    }

    /// Whether two `htu` values name the same resource: equal once the query
    /// and fragment are removed, the scheme and host compared without case.
    static boolean sameUri(String expected, String claimed) {
        if (claimed == null) {
            return false;
        }
        String a = strip(expected);
        String b = strip(claimed);
        int aPath = pathStart(a);
        int bPath = pathStart(b);
        return aPath == bPath && a.regionMatches(true, 0, b, 0, aPath)
                && a.substring(aPath).equals(b.substring(bPath));
    }

    private static String strip(String uri) {
        int cut = uri.length();
        int query = uri.indexOf('?');
        int fragment = uri.indexOf('#');
        if (query >= 0) {
            cut = query;
        }
        if (fragment >= 0 && fragment < cut) {
            cut = fragment;
        }
        return uri.substring(0, cut);
    }

    private static int pathStart(String uri) {
        int scheme = uri.indexOf("://");
        int slash = scheme < 0 ? -1 : uri.indexOf('/', scheme + 3);
        return slash < 0 ? uri.length() : slash;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> stringKeys(Map map) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        for (Object entry : map.entrySet()) {
            Map.Entry e = (Map.Entry) entry;
            out.put(String.valueOf(e.getKey()), e.getValue());
        }
        return out;
    }

    private static final class AcceptAll implements OAuth2TokenValidator<Jwt> {
        static final AcceptAll INSTANCE = new AcceptAll();

        @Override
        public OAuth2TokenValidatorResult validate(Jwt token) {
            return OAuth2TokenValidatorResult.success();
        }
    }

    /// The proofs of the last few minutes, at most 100,000 of them.
    private static final class InMemoryReplayCache implements ReplayCache {
        private static final int MAX = 100000;
        private final LinkedHashMap<String, Long> seen = new LinkedHashMap<String, Long>();
        private final Clock clock;

        InMemoryReplayCache(Clock clock) {
            this.clock = clock;
        }

        @Override
        public synchronized boolean firstUse(String jtiHash, long expiresAt) {
            long now = clock.currentTimeMillis();
            Iterator<Map.Entry<String, Long>> oldest = seen.entrySet().iterator();
            while (oldest.hasNext()) {
                Map.Entry<String, Long> entry = oldest.next();
                if (entry.getValue().longValue() > now) {
                    break;
                }
                oldest.remove();
            }
            if (seen.containsKey(jtiHash) || seen.size() >= MAX) {
                // Full of proofs still inside their window: refuse rather
                // than forget one, or a flood of proofs would make room to
                // replay a captured one.
                return false;
            }
            seen.put(jtiHash, Long.valueOf(expiresAt));
            return true;
        }
    }
}
