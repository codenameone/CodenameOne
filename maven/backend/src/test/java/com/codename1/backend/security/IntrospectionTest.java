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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.codename1.backend.Config;
import com.codename1.backend.HttpServer;
import com.codename1.backend.security.SecuredServer.Reply;
import com.codename1.backend.security.core.userdetails.InMemoryUserDetailsManager;
import com.codename1.backend.security.core.userdetails.User;
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.security.oauth2.core.AuthorizationGrantType;
import com.codename1.backend.security.oauth2.core.ClientAuthenticationMethod;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerKeys;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerSettings;
import com.codename1.backend.security.oauth2.server.authorization.ClientSettings;
import com.codename1.backend.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationService;
import com.codename1.backend.security.oauth2.server.authorization.InMemoryRegisteredClientRepository;
import com.codename1.backend.security.oauth2.server.authorization.RegisteredClient;
import com.codename1.backend.security.oauth2.server.authorization.TokenSettings;
import com.codename1.backend.security.oauth2.server.resource.RemoteOpaqueTokenIntrospector;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/// RFC 7662 token introspection, opaque access tokens, and a resource server
/// that verifies tokens by introspecting them.
class IntrospectionTest {
    private static final String FORM = "application/x-www-form-urlencoded";

    private static final HttpServer.Handler APP = request -> {
        Authentication who = com.codename1.impl.backend.security.SecuritySupport.authentication();
        return HttpServer.Response.text(200, who == null ? "nobody" : who.getName() + " "
                + who.getAuthorities());
    };

    private final OAuth2Testing.Ticking clock = new OAuth2Testing.Ticking();
    private String issuer;

    private static RegisteredClient.Builder service(String id, String clientId) {
        return RegisteredClient.withId(id).clientId(clientId)
                .clientSecret(OAuth2Testing.PLAIN.encode(clientId + "-secret"))
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .scope("orders:read").scope("orders:write");
    }

    private SecuredServer start(boolean resourceServer) throws Exception {
        int port = OAuth2Testing.freePort();
        issuer = "http://127.0.0.1:" + port;
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        settings.setProperty(AuthorizationServerSettings.ISSUER, issuer);
        InMemoryRegisteredClientRepository clients = new InMemoryRegisteredClientRepository(
                service("1", "svc").build(),
                service("2", "opaque").tokenSettings(TokenSettings.builder()
                        .referenceAccessTokens(true).build()).build(),
                service("3", "rs").clientSettings(ClientSettings.builder()
                        .introspectAnyToken(true).build()).build(),
                service("4", "other").build(),
                RegisteredClient.withId("5").clientId("app")
                        .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                        .redirectUri("http://127.0.0.1/cb").scope("openid").build());
        Object[] users = {new InMemoryUserDetailsManager(
                User.withUsername("ada").password("{noop}ada-pw").roles("USER").build())};
        return SecuredServer.start(settings, "test", users, APP, http -> {
            http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                    .authorizationServer(as -> as.registeredClientRepository(clients)
                            .authorizationService(new InMemoryOAuth2AuthorizationService())
                            .clientSecretEncoder(OAuth2Testing.PLAIN).clock(clock));
            if (resourceServer) {
                http.oauth2ResourceServer(rs -> rs.opaqueToken(o -> o
                        .introspectionUri(issuer + "/oauth2/introspect")
                        .introspectionClientCredentials("rs", "rs-secret")));
            }
            return http.build();
        });
    }

    /// An issuer read on every request: a token names the address of the moment, whatever
    /// the setting says, and outside a development profile a request made while there is
    /// none is refused rather than signed for whatever `Host` it named.
    @Test
    void anIssuerThatChangesIsReadOnEveryRequest() throws Exception {
        final String[] now = {"https://one.example.com"};
        final java.util.List<Jwk> keys = AuthorizationServerKeys.load(Config.of(new Properties(), "dev")).getKeys();
        for (String profile : new String[] {"prod", "dev"}) {
            int port = OAuth2Testing.freePort();
            Properties settings = new Properties();
            settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
            settings.setProperty(AuthorizationServerSettings.ISSUER, "https://setting.example.com");
            now[0] = "https://one.example.com";
            SecuredServer server = SecuredServer.start(settings, profile, new Object[] {
                    new InMemoryUserDetailsManager(User.withUsername("ada").password("{noop}ada-pw")
                            .roles("USER").build())}, APP, http -> http
                    .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                    .authorizationServer(as -> as
                            // the source answers instead of a fixed issuer, also when it has none
                            .settings(AuthorizationServerSettings.builder().issuer("https://fixed.example.com")
                                    .issuerSource(() -> now[0]).build())
                            .registeredClientRepository(new InMemoryRegisteredClientRepository(
                                    service("1", "svc").build()))
                            .authorizationService(new InMemoryOAuth2AuthorizationService())
                            .jwkSource(() -> keys)
                            .clientSecretEncoder(OAuth2Testing.PLAIN).clock(clock)).build());
            try {
                String metadata = "/.well-known/oauth-authorization-server";
                assertEquals("https://one.example.com", json(server.call("GET", metadata, null, null)).get("issuer"));
                now[0] = "https://two.example.com";
                assertEquals("https://two.example.com", json(server.call("GET", metadata, null, null)).get("issuer"));
                now[0] = null;
                Reply none = server.call("GET", metadata, null, null, "Host", "evil.example.com");
                if ("prod".equals(profile)) {
                    assertEquals(503, none.status, none.toString());
                    assertFalse(none.toString().contains("evil.example.com"), none.toString());
                } else {
                    assertEquals(200, none.status, none.toString());
                }
            } finally {
                server.close();
            }
        }
    }

    private static String token(SecuredServer server, String client) throws Exception {
        Reply reply = server.call("POST", "/oauth2/token", form("grant_type", "client_credentials",
                "scope", "orders:read"), FORM, "Authorization", OAuth2Testing.basic(client, client + "-secret"));
        assertEquals(200, reply.status, reply.toString());
        return (String) json(reply).get("access_token");
    }

    private static Map introspect(SecuredServer server, String caller, String token) throws Exception {
        Reply reply = server.call("POST", "/oauth2/introspect", form("token", token), FORM,
                "Authorization", OAuth2Testing.basic(caller, caller + "-secret"));
        assertEquals(200, reply.status, reply.toString());
        assertEquals("no-store", reply.header("Cache-Control"));
        return json(reply);
    }

    private static void inactive(Map answer) {
        assertEquals(Boolean.FALSE, answer.get("active"), answer.toString());
        assertEquals(1, answer.size(), "an inactive answer says nothing else: " + answer);
    }

    @Test
    void aJwtIsActiveForItsClientAndForAResourceServer() throws Exception {
        try (SecuredServer server = start(false)) {
            String jwt = token(server, "svc");
            assertTrue(jwt.indexOf('.') > 0);
            Map own = introspect(server, "svc", jwt);
            assertEquals(Boolean.TRUE, own.get("active"));
            assertEquals("svc", own.get("client_id"));
            assertEquals("orders:read", own.get("scope"));
            assertEquals(issuer, own.get("iss"));
            assertEquals("Bearer", own.get("token_type"));
            assertTrue(own.get("exp") instanceof Number);
            assertEquals(Boolean.TRUE, introspect(server, "rs", jwt).get("active"));
            // Another client learns nothing about it.
            inactive(introspect(server, "other", jwt));
            inactive(introspect(server, "svc", "not-a-token"));
            inactive(introspect(server, "svc", jwt + "x"));
            clock.now += 3600_000L;
            inactive(introspect(server, "svc", jwt));
        }
    }

    @Test
    void anOpaqueTokenIsKeptHereAndRevocable() throws Exception {
        try (SecuredServer server = start(false)) {
            String opaque = token(server, "opaque");
            assertFalse(opaque.indexOf('.') >= 0, opaque);
            Map answer = introspect(server, "rs", opaque);
            assertEquals(Boolean.TRUE, answer.get("active"), answer.toString());
            assertEquals("opaque", answer.get("client_id"));
            assertEquals("orders:read", answer.get("scope"));
            assertEquals("opaque", answer.get("sub"));
            // Only the client it was issued to may revoke it.
            assertEquals(200, server.call("POST", "/oauth2/revoke", form("token", opaque), FORM,
                    "Authorization", OAuth2Testing.basic("other", "other-secret")).status);
            assertEquals(Boolean.TRUE, introspect(server, "rs", opaque).get("active"));
            assertEquals(200, server.call("POST", "/oauth2/revoke", form("token", opaque), FORM,
                    "Authorization", OAuth2Testing.basic("opaque", "opaque-secret")).status);
            inactive(introspect(server, "rs", opaque));
            inactive(introspect(server, "opaque", opaque));
        }
    }

    @Test
    void anOpaqueTokenExpires() throws Exception {
        try (SecuredServer server = start(false)) {
            String opaque = token(server, "opaque");
            clock.now += 3600_000L;
            inactive(introspect(server, "rs", opaque));
        }
    }

    @Test
    void callersMustAuthenticateAsConfidentialClients() throws Exception {
        try (SecuredServer server = start(false)) {
            String jwt = token(server, "svc");
            Reply anonymous = server.call("POST", "/oauth2/introspect", form("token", jwt), FORM);
            assertEquals(401, anonymous.status);
            Reply publicClient = server.call("POST", "/oauth2/introspect", form("token", jwt,
                    "client_id", "app"), FORM);
            assertEquals(401, publicClient.status, publicClient.toString());
            assertEquals("invalid_client", json(publicClient).get("error"));
            Reply get = server.call("GET", "/oauth2/introspect?" + form("token", jwt), null, null,
                    "Authorization", OAuth2Testing.basic("svc", "svc-secret"));
            assertTrue(get.status >= 400, get.toString());
        }
    }

    @Test
    void metadataNamesTheEndpoint() throws Exception {
        try (SecuredServer server = start(false)) {
            Map m = json(server.get("/.well-known/oauth-authorization-server"));
            assertEquals(issuer + "/oauth2/introspect", m.get("introspection_endpoint"));
            assertTrue(((java.util.List) m.get("introspection_endpoint_auth_methods_supported"))
                    .contains("private_key_jwt"));
            assertFalse(((java.util.List) m.get("introspection_endpoint_auth_methods_supported"))
                    .contains("none"));
        }
    }

    @Test
    void aResourceServerAcceptsWhatIntrospectionSaysIsActive() throws Exception {
        try (SecuredServer server = start(true)) {
            String opaque = token(server, "opaque");
            Reply ok = server.get("/orders", "Authorization", "Bearer " + opaque);
            assertEquals(200, ok.status, ok.toString());
            assertTrue(ok.body.startsWith("opaque "), ok.body);
            assertTrue(ok.body.contains("SCOPE_orders:read"), ok.body);
            // A JWT is introspected as well; the resource server never reads it.
            assertEquals(200, server.get("/orders", "Authorization", "Bearer " + token(server, "svc")).status);
            server.call("POST", "/oauth2/revoke", form("token", opaque), FORM,
                    "Authorization", OAuth2Testing.basic("opaque", "opaque-secret"));
            Reply revoked = server.get("/orders", "Authorization", "Bearer " + opaque);
            assertEquals(401, revoked.status, revoked.toString());
            assertTrue(String.valueOf(revoked.header("WWW-Authenticate")).contains("invalid_token"),
                    revoked.toString());
        }
    }

    @Test
    void theRemoteIntrospectorRefusesARefreshToken() throws Exception {
        RemoteOpaqueTokenIntrospector introspector = new RemoteOpaqueTokenIntrospector(
                "https://as.example/introspect", "rs", "pw");
        introspector.setTransport((uri, headers, body) ->
                new com.codename1.backend.security.oauth2.client.credentials.TokenEndpoint.Response(200,
                        "{\"active\":true,\"sub\":\"ada\",\"token_type\":\"refresh_token\"}"));
        assertThrows(com.codename1.backend.security.oauth2.server.resource.InvalidBearerTokenException.class,
                () -> introspector.introspect("r"));
    }

    @Test
    void theRemoteIntrospectorCachesOnlyAsLongAsAsked() throws Exception {
        int[] calls = {0};
        RemoteOpaqueTokenIntrospector introspector = new RemoteOpaqueTokenIntrospector(
                "https://as.example/introspect", "rs", "pw");
        OAuth2Testing.Ticking time = new OAuth2Testing.Ticking();
        introspector.setClock(time);
        long exp = time.now / 1000L + 100;
        introspector.setTransport((uri, headers, body) -> {
            calls[0]++;
            assertTrue(headers.contains("Authorization: Basic cnM6cHc="), headers.toString());
            return new com.codename1.backend.security.oauth2.client.credentials.TokenEndpoint.Response(200,
                    "{\"active\":true,\"sub\":\"ada\",\"exp\":" + exp + "}");
        });
        assertEquals("ada", introspector.introspect("t").get("sub"));
        assertNull(introspector.introspect("t").get("active"));
        assertEquals(2, calls[0]);
        introspector.setCacheSeconds(300);
        introspector.introspect("t");
        introspector.introspect("t");
        assertEquals(3, calls[0]);
        // Never past the token's own expiry.
        time.now += 101_000L;
        try {
            introspector.introspect("t");
        } catch (com.codename1.backend.security.oauth2.server.resource.InvalidBearerTokenException expired) {
            assertEquals(4, calls[0]);
            return;
        }
        throw new AssertionError("an expired token was accepted");
    }
}
