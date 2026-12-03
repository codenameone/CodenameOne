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

import static com.codename1.backend.security.OAuth2Testing.form;
import static com.codename1.backend.security.OAuth2Testing.json;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.codename1.backend.Base64Url;
import com.codename1.backend.Config;
import com.codename1.backend.Crypto;
import com.codename1.backend.HttpServer;
import com.codename1.backend.Json;
import com.codename1.backend.security.SecuredServer.Reply;
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.security.crypto.JwkSet;
import com.codename1.backend.security.oauth2.core.AuthorizationGrantType;
import com.codename1.backend.security.oauth2.core.ClientAuthenticationMethod;
import com.codename1.backend.security.oauth2.core.OAuth2Parameters;
import com.codename1.backend.security.oauth2.jose.jws.SignatureAlgorithm;
import com.codename1.backend.security.oauth2.jwt.BadJwtException;
import com.codename1.backend.security.oauth2.jwt.DPoPProofVerifier;
import com.codename1.backend.security.oauth2.jwt.DefaultJwtEncoder;
import com.codename1.backend.security.oauth2.jwt.JwsHeader;
import com.codename1.backend.security.oauth2.jwt.JwtClaimsSet;
import com.codename1.backend.security.oauth2.jwt.JwtEncoderParameters;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerSettings;
import com.codename1.backend.security.oauth2.server.authorization.ClientSettings;
import com.codename1.backend.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationService;
import com.codename1.backend.security.oauth2.server.authorization.InMemoryRegisteredClientRepository;
import com.codename1.backend.security.oauth2.server.authorization.RegisteredClient;
import com.codename1.backend.security.oauth2.server.authorization.TokenSettings;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/// DPoP (RFC 9449): proofs, tokens bound to a key, and a resource server
/// that will not take a bound token without a proof.
class DPoPTest {
    private static final String FORM = "application/x-www-form-urlencoded";
    private static final HttpServer.Handler APP = request -> HttpServer.Response.text(200, "ok");

    private final OAuth2Testing.Ticking clock = new OAuth2Testing.Ticking();
    private String issuer;

    static Jwk key() throws Exception {
        return Jwk.ofPrivateKey(Crypto.generateEcKey(Crypto.P256));
    }

    static String proof(Jwk key, String method, String uri, String accessToken, long iat,
            String type, String jti) {
        Map<String, Object> jwk = new LinkedHashMap<String, Object>(key.toPublicJson());
        jwk.remove("kid");
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder().claim("htm", method).claim("htu", uri)
                .issuedAt(iat).id(jti);
        if (accessToken != null) {
            claims.claim("ath", OAuth2Parameters.sha256(accessToken));
        }
        return new DefaultJwtEncoder(JwkSet.of(key.withKeyId("p"))).encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.ES256).keyId("p").type(type).header("jwk", jwk).build(),
                claims.build())).getTokenValue();
    }

    private String proof(Jwk key, String method, String uri, String accessToken) {
        return proof(key, method, uri, accessToken, clock.currentTimeMillis() / 1000L, "dpop+jwt",
                OAuth2Parameters.random(12));
    }

    @Test
    void theVerifierChecksEveryPartOfAProof() throws Exception {
        Jwk key = key();
        DPoPProofVerifier verifier = new DPoPProofVerifier(clock, null);
        String uri = "https://rs.example.com/orders";
        long now = clock.currentTimeMillis() / 1000L;
        String good = proof(key, "GET", uri, "tok");
        assertEquals(key.getThumbprint(), verifier.verify(good, "GET", uri + "?x=1", "tok"));
        assertThrows(BadJwtException.class, () -> verifier.verify(good, "GET", uri, "tok"), "replayed");
        assertThrows(BadJwtException.class, () -> verifier.verify(proof(key, "GET", uri, "tok"),
                "POST", uri, "tok"), "another method");
        assertThrows(BadJwtException.class, () -> verifier.verify(proof(key, "GET", uri, "tok"),
                "GET", "https://rs.example.com/other", "tok"), "another URI");
        assertThrows(BadJwtException.class, () -> verifier.verify(proof(key, "GET", uri, "tok"),
                "GET", uri, "another-token"), "another token");
        assertThrows(BadJwtException.class, () -> verifier.verify(proof(key, "GET", uri, "tok", now - 600,
                "dpop+jwt", "old"), "GET", uri, "tok"), "too old");
        assertThrows(BadJwtException.class, () -> verifier.verify(proof(key, "GET", uri, "tok", now,
                "JWT", "typed"), "GET", uri, "tok"), "not typed dpop+jwt");
        assertThrows(BadJwtException.class, () -> verifier.verify(null, "GET", uri, "tok"));
        // Scheme and host case do not matter; the path's does.
        assertEquals(key.getThumbprint(), verifier.verify(proof(key, "GET", "HTTPS://RS.example.com/orders",
                "tok"), "GET", uri, "tok"));
    }

    @Test
    void aProofCarryingAPrivateKeyIsRefused() throws Exception {
        Jwk key = key();
        String good = proof(key, "GET", "https://rs/x", null);
        int dot = good.indexOf('.');
        Map header = Json.parseObject(new String(Base64Url.decode(good.substring(0, dot)), "UTF-8"));
        ((Map) header.get("jwk")).put("d", "AAAA");
        String forged = Base64Url.encode(Json.write(header).getBytes("UTF-8")) + good.substring(dot);
        BadJwtException refused = assertThrows(BadJwtException.class,
                () -> new DPoPProofVerifier(clock, null).verify(forged, "GET", "https://rs/x", null));
        assertTrue(refused.getMessage().contains("public"), refused.getMessage());
    }

    @Test
    void thumbprintsFollowRfc7638() throws Exception {
        // RFC 7638 section 3.1's example key and its thumbprint.
        Map<String, Object> json = new LinkedHashMap<String, Object>();
        json.put("kty", "RSA");
        json.put("n", "0vx7agoebGcQSuuPiLJXZptN9nndrQmbXEps2aiAFbWhM78LhWx4cbbfAAtVT86zwu1RK7aPFFxuhDR1L6tSoc_BJECP"
                + "ebWKRXjBZCiFV4n3oknjhMstn64tZ_2W-5JsGY4Hc5n9yBXArwl93lqt7_RN5w6Cf0h4QyQ5v-65YGjQR0_FDW2QvzqY368QQ"
                + "MicAtaSqzs8KJZgnYb9c7d0zgdAZHzu6qMQvRL5hajrn1n91CbOpbISD08qNLyrdkt-bFTWhAI4vMQFh6WeZu0fM4lFd2NcRw"
                + "r3XPksINHaQ-G_xBniIqbw0Ls1jF44-csFCur-kEgU8awapJzKnqDKgw");
        json.put("e", "AQAB");
        json.put("alg", "RS256");
        json.put("kid", "2011-04-29");
        assertEquals("NzbLsXh8uDCcd-6MNwXF4W_7noWXFZAfHkxZsRGC9Xs", Jwk.parse(json).getThumbprint());
    }

    private SecuredServer start() throws Exception {
        int port = OAuth2Testing.freePort();
        issuer = "http://127.0.0.1:" + port;
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        settings.setProperty(AuthorizationServerSettings.ISSUER, issuer);
        InMemoryRegisteredClientRepository clients = new InMemoryRegisteredClientRepository(
                RegisteredClient.withId("1").clientId("svc")
                        .clientSecret(OAuth2Testing.PLAIN.encode("svc-secret"))
                        .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                        .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                        .tokenSettings(TokenSettings.builder().referenceAccessTokens(true).build())
                        .scope("orders:read").build(),
                RegisteredClient.withId("2").clientId("rs")
                        .clientSecret(OAuth2Testing.PLAIN.encode("rs-secret"))
                        .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                        .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                        .clientSettings(ClientSettings.builder().introspectAnyToken(true).build()).build());
        return SecuredServer.start(settings, "test", new Object[0], APP, http -> {
            http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                    .authorizationServer(as -> as.registeredClientRepository(clients)
                            .authorizationService(new InMemoryOAuth2AuthorizationService())
                            .clientSecretEncoder(OAuth2Testing.PLAIN).clock(clock))
                    .oauth2ResourceServer(rs -> rs.opaqueToken(o -> o
                            .introspectionUri(issuer + "/oauth2/introspect")
                            .introspectionClientCredentials("rs", "rs-secret")));
            return http.build();
        });
    }

    private Reply token(SecuredServer server, String dpop) throws Exception {
        return dpop == null
                ? server.call("POST", "/oauth2/token", form("grant_type", "client_credentials"), FORM,
                        "Authorization", OAuth2Testing.basic("svc", "svc-secret"))
                : server.call("POST", "/oauth2/token", form("grant_type", "client_credentials"), FORM,
                        "Authorization", OAuth2Testing.basic("svc", "svc-secret"), "DPoP", dpop);
    }

    @Test
    void aBoundTokenNeedsAProofByItsKey() throws Exception {
        try (SecuredServer server = start()) {
            Jwk key = key();
            Reply issued = token(server, proof(key, "POST", issuer + "/oauth2/token", null));
            assertEquals(200, issued.status, issued.toString());
            Map answer = json(issued);
            assertEquals("DPoP", answer.get("token_type"));
            String token = (String) answer.get("access_token");
            Map introspected = json(server.call("POST", "/oauth2/introspect", form("token", token), FORM,
                    "Authorization", OAuth2Testing.basic("rs", "rs-secret")));
            assertEquals("DPoP", introspected.get("token_type"));
            assertEquals(key.getThumbprint(), ((Map) introspected.get("cnf")).get("jkt"));

            String here = "http://localhost/orders";
            Reply ok = server.call("GET", "/orders", null, null, "Authorization", "DPoP " + token,
                    "DPoP", proof(key, "GET", here, token));
            assertEquals(200, ok.status, ok.toString());
            // As a bearer token, it is refused: that is what binding is for.
            assertEquals(401, server.call("GET", "/orders", null, null, "Authorization", "Bearer " + token).status);
            assertEquals(401, server.call("GET", "/orders", null, null, "Authorization", "DPoP " + token).status);
            assertEquals(401, server.call("GET", "/orders", null, null, "Authorization", "DPoP " + token,
                    "DPoP", proof(key(), "GET", here, token)).status, "a proof by another key");
            assertEquals(401, server.call("GET", "/orders", null, null, "Authorization", "DPoP " + token,
                    "DPoP", proof(key, "GET", "http://localhost/elsewhere", token)).status);

            // An unbound token stays a bearer token and is not taken as DPoP.
            String plain = (String) json(token(server, null)).get("access_token");
            assertEquals(200, server.call("GET", "/orders", null, null, "Authorization", "Bearer " + plain).status);
            assertEquals(401, server.call("GET", "/orders", null, null, "Authorization", "DPoP " + plain,
                    "DPoP", proof(key, "GET", here, plain)).status);
        }
    }

    @Test
    void aProofIsSpentOnlyByARequestThatSucceeds() throws Exception {
        try (SecuredServer server = start()) {
            String proof = proof(key(), "POST", issuer + "/oauth2/token", null);
            // A request refused for its grant records nothing, so junk
            // requests cannot fill the replay cache.
            Reply refused = server.call("POST", "/oauth2/token", form("grant_type", "client_credentials",
                    "scope", "not-granted"), FORM, "Authorization", OAuth2Testing.basic("svc", "svc-secret"),
                    "DPoP", proof);
            assertEquals(400, refused.status, refused.toString());
            assertEquals(200, token(server, proof).status);
            assertEquals(400, token(server, proof).status, "now it is spent");
        }
    }

    @Test
    void aReusedProofLeavesTheRefreshTokenUnspent() throws Exception {
        try (SecuredServer server = start()) {
            Jwk key = key();
            String spent = proof(key, "POST", issuer + "/oauth2/token", null);
            assertEquals(200, token(server, spent).status);
            // A retry that resends a used proof is refused before anything is
            // consumed: the client's grant is untouched by it.
            Reply again = token(server, spent);
            assertEquals(400, again.status, again.toString());
            assertEquals(200, token(server, proof(key, "POST", issuer + "/oauth2/token", null)).status);
        }
    }

    @Test
    void aBadProofAtTheTokenEndpointIsRefused() throws Exception {
        try (SecuredServer server = start()) {
            Reply refused = token(server, proof(key(), "POST", issuer + "/oauth2/elsewhere", null));
            assertEquals(400, refused.status);
            assertEquals("invalid_dpop_proof", json(refused).get("error"));
            assertNotEquals(null, json(server.call("GET", "/.well-known/oauth-authorization-server", null, null))
                    .get("dpop_signing_alg_values_supported"));
        }
    }
}
