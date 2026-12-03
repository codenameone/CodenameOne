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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.codename1.backend.Config;
import com.codename1.backend.HttpServer;
import com.codename1.backend.security.SecuredServer.Reply;
import com.codename1.backend.security.core.userdetails.InMemoryUserDetailsManager;
import com.codename1.backend.security.core.userdetails.User;
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.security.crypto.JwkSet;
import com.codename1.backend.security.crypto.KeyFiles;
import com.codename1.backend.security.crypto.KeyFixtures;
import com.codename1.backend.security.oauth2.core.AuthorizationGrantType;
import com.codename1.backend.security.oauth2.core.ClientAuthenticationMethod;
import com.codename1.backend.security.oauth2.core.OAuth2Parameters;
import com.codename1.backend.security.oauth2.jose.jws.SignatureAlgorithm;
import com.codename1.backend.security.oauth2.jwt.DefaultJwtEncoder;
import com.codename1.backend.security.oauth2.jwt.JwsHeader;
import com.codename1.backend.security.oauth2.jwt.JwtClaimsSet;
import com.codename1.backend.security.oauth2.jwt.JwtEncoderParameters;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerSettings;
import com.codename1.backend.security.oauth2.server.authorization.ClientSettings;
import com.codename1.backend.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationService;
import com.codename1.backend.security.oauth2.server.authorization.InMemoryRegisteredClientRepository;
import com.codename1.backend.security.oauth2.server.authorization.RegisteredClient;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/// `private_key_jwt` at the authorization server, RFC 7523 section 2.2: a
/// client proves itself with a JWT signed by its private key.
class ClientAssertionTest {
    private static final String FORM = "application/x-www-form-urlencoded";
    private static final String BEARER = "urn:ietf:params:oauth:client-assertion-type:jwt-bearer";

    private static final HttpServer.Handler APP = request -> HttpServer.Response.text(200, "app");

    private final OAuth2Testing.Ticking clock = new OAuth2Testing.Ticking();
    private String issuer;

    private static Jwk rsaPrivate() throws Exception {
        return Jwk.ofPrivateKey(KeyFiles.privateKey(KeyFixtures.RSA_PKCS8_PEM)).withKeyId("k1");
    }

    private static Jwk ecPrivate() throws Exception {
        return Jwk.ofPrivateKey(KeyFiles.privateKey(KeyFixtures.EC256_PKCS8_PEM)).withKeyId("k1");
    }

    private static String publicJwks() throws Exception {
        return JwkSet.of(Jwk.ofPublicKey(KeyFiles.publicKey(KeyFixtures.RSA_PUBLIC_PEM)).withKeyId("k1"))
                .toJson();
    }

    private SecuredServer start() throws Exception {
        int port = OAuth2Testing.freePort();
        issuer = "http://127.0.0.1:" + port;
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        settings.setProperty(AuthorizationServerSettings.ISSUER, issuer);
        InMemoryRegisteredClientRepository clients = new InMemoryRegisteredClientRepository(
                RegisteredClient.withId("1").clientId("signer")
                        .clientAuthenticationMethod(ClientAuthenticationMethod.PRIVATE_KEY_JWT)
                        .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                        .scope("api")
                        .clientSettings(ClientSettings.builder().jwks(publicJwks()).build())
                        .build(),
                RegisteredClient.withId("2").clientId("secretive")
                        .clientSecret(OAuth2Testing.PLAIN.encode("s3cret"))
                        .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                        .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                        .scope("api")
                        .clientSettings(ClientSettings.builder().jwks(publicJwks()).build())
                        .build());
        Object[] users = {new InMemoryUserDetailsManager(
                User.withUsername("ada").password("{noop}ada-pw").roles("USER").build())};
        return SecuredServer.start(settings, "test", users, APP,
                http -> http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                        .authorizationServer(as -> as.registeredClientRepository(clients)
                                .authorizationService(new InMemoryOAuth2AuthorizationService())
                                .clientSecretEncoder(OAuth2Testing.PLAIN).clock(clock))
                        .build());
    }

    private String assertion(Jwk key, String iss, String sub, String aud, long lifetimeSeconds,
                             String jti) {
        long now = clock.now / 1000L;
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder().issuer(iss).subject(sub).audience(aud)
                .issuedAt(now).expiresAt(now + lifetimeSeconds);
        if (jti != null) {
            claims.id(jti);
        }
        SignatureAlgorithm algorithm = "EC".equals(key.getKeyType()) ? SignatureAlgorithm.ES256
                : SignatureAlgorithm.RS256;
        return new DefaultJwtEncoder(JwkSet.of(key)).encode(JwtEncoderParameters.from(
                JwsHeader.with(algorithm).keyId("k1").build(), claims.build())).getTokenValue();
    }

    private String good() throws Exception {
        return assertion(rsaPrivate(), "signer", "signer", issuer + "/oauth2/token", 60,
                OAuth2Parameters.random(16));
    }

    private static Reply grant(SecuredServer server, String assertion, String... more) throws Exception {
        String body = form("grant_type", "client_credentials", "scope", "api",
                "client_assertion_type", BEARER, "client_assertion", assertion);
        if (more.length > 0) {
            body += "&" + form(more);
        }
        return server.call("POST", "/oauth2/token", body, FORM);
    }

    private static void invalidClient(Reply reply) throws Exception {
        assertEquals(401, reply.status, reply.toString());
        assertEquals("invalid_client", json(reply).get("error"), reply.toString());
    }

    @Test
    void aSignedAssertionGetsAToken() throws Exception {
        try (SecuredServer server = start()) {
            Reply reply = grant(server, good());
            assertEquals(200, reply.status, reply.toString());
            assertTrue(json(reply).get("access_token") instanceof String);
            // The issuer itself is an audience the RFC allows.
            assertEquals(200, grant(server, assertion(rsaPrivate(), "signer", "signer", issuer, 60,
                    "by-issuer")).status);
            // And client_id may be sent beside it, when it agrees.
            assertEquals(200, grant(server, good(), "client_id", "signer").status);
            invalidClient(grant(server, good(), "client_id", "secretive"));
        }
    }

    @Test
    void anAssertionWorksOnce() throws Exception {
        try (SecuredServer server = start()) {
            String once = good();
            assertEquals(200, grant(server, once).status);
            invalidClient(grant(server, once));
        }
    }

    @Test
    void forgedAndStaleAssertionsAreRefused() throws Exception {
        try (SecuredServer server = start()) {
            String token = issuer + "/oauth2/token";
            // Signed by a key the client did not register.
            invalidClient(grant(server, assertion(ecPrivate(), "signer", "signer", token, 60, "a")));
            // Addressed to another server.
            invalidClient(grant(server, assertion(rsaPrivate(), "signer", "signer",
                    "https://elsewhere.example/token", 60, "b")));
            // iss and sub disagree.
            invalidClient(grant(server, assertion(rsaPrivate(), "other", "signer", token, 60, "c")));
            // No jti.
            invalidClient(grant(server, assertion(rsaPrivate(), "signer", "signer", token, 60, null)));
            // Lives too long to be remembered until it expires.
            invalidClient(grant(server, assertion(rsaPrivate(), "signer", "signer", token, 3600, "d")));
            // Expired.
            String stale = assertion(rsaPrivate(), "signer", "signer", token, 30, "e");
            clock.now += 120000L;
            invalidClient(grant(server, stale));
            // A refused assertion did not use up its jti: the real one still works.
            assertEquals(200, grant(server, assertion(rsaPrivate(), "signer", "signer", token, 60,
                    "a")).status);
            // Tampered payload.
            String[] parts = good().split("\\.");
            invalidClient(grant(server, parts[0] + "." + parts[1] + "x." + parts[2]));
            // Wrong assertion type.
            invalidClient(server.call("POST", "/oauth2/token", form("grant_type",
                    "client_credentials", "client_assertion_type", "urn:other",
                    "client_assertion", good()), FORM));
        }
    }

    @Test
    void aClientMustBeRegisteredForTheMethod() throws Exception {
        try (SecuredServer server = start()) {
            // secretive has keys, but was registered for client_secret_post only.
            invalidClient(grant(server, assertion(rsaPrivate(), "secretive", "secretive",
                    issuer + "/oauth2/token", 60, "x")));
            // And signer has no secret to fall back to.
            invalidClient(server.call("POST", "/oauth2/token", form("grant_type",
                    "client_credentials", "client_id", "signer", "client_secret", "x"), FORM));
        }
    }

    @Test
    void oneMethodPerRequest() throws Exception {
        try (SecuredServer server = start()) {
            invalidClient(grant(server, good(), "client_secret", "s3cret"));
            invalidClient(server.call("POST", "/oauth2/token", form("grant_type",
                    "client_credentials", "client_assertion_type", BEARER, "client_assertion",
                    good()), FORM, "Authorization", OAuth2Testing.basic("secretive", "s3cret")));
        }
    }

    @Test
    void revocationAcceptsAnAssertionAddressedToIt() throws Exception {
        try (SecuredServer server = start()) {
            Reply reply = server.call("POST", "/oauth2/revoke", form("token", "nothing",
                    "client_assertion_type", BEARER, "client_assertion", assertion(rsaPrivate(),
                            "signer", "signer", issuer + "/oauth2/revoke", 60, "r")), FORM);
            assertEquals(200, reply.status, reply.toString());
        }
    }

    @Test
    void metadataAdvertisesTheMethod() throws Exception {
        try (SecuredServer server = start()) {
            java.util.Map m = json(server.get("/.well-known/oauth-authorization-server"));
            assertTrue(((List) m.get("token_endpoint_auth_methods_supported")).contains("private_key_jwt"));
            assertTrue(((List) m.get("token_endpoint_auth_signing_alg_values_supported")).contains("ES256"));
            assertFalse(((List) m.get("token_endpoint_auth_signing_alg_values_supported")).contains("HS256"));
        }
    }
}
