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
import static com.codename1.backend.security.OAuth2Testing.query;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.codename1.backend.Config;
import com.codename1.backend.HttpServer;
import com.codename1.backend.security.SecuredServer.Reply;
import com.codename1.backend.security.core.userdetails.InMemoryUserDetailsManager;
import com.codename1.backend.security.core.userdetails.User;
import com.codename1.backend.security.oauth2.core.AuthorizationGrantType;
import com.codename1.backend.security.oauth2.core.ClientAuthenticationMethod;
import com.codename1.backend.security.oauth2.core.OAuth2Parameters;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerSettings;
import com.codename1.backend.security.oauth2.server.authorization.ClientSettings;
import com.codename1.backend.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationService;
import com.codename1.backend.security.oauth2.server.authorization.InMemoryRegisteredClientRepository;
import com.codename1.backend.security.oauth2.server.authorization.RegisteredClient;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/// RFC 9126 pushed authorization requests.
class PushedAuthorizationTest {
    private static final String FORM = "application/x-www-form-urlencoded";
    private static final String CB = "https://web.example/cb";
    private static final HttpServer.Handler APP = request -> HttpServer.Response.text(200, "app");

    private final OAuth2Testing.Ticking clock = new OAuth2Testing.Ticking();

    private static RegisteredClient.Builder web(String id, String clientId) {
        return RegisteredClient.withId(id).clientId(clientId)
                .clientSecret(OAuth2Testing.PLAIN.encode("secret"))
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(CB).scope("openid").scope("orders:read");
    }

    private SecuredServer start() throws Exception {
        int port = OAuth2Testing.freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        settings.setProperty(AuthorizationServerSettings.ISSUER, "http://127.0.0.1:" + port);
        InMemoryRegisteredClientRepository clients = new InMemoryRegisteredClientRepository(
                web("1", "web").build(),
                web("2", "strict").clientSettings(ClientSettings.builder()
                        .requirePushedAuthorizationRequests(true).build()).build(),
                web("3", "other").build(),
                web("4", "asks").clientSettings(ClientSettings.builder()
                        .requireAuthorizationConsent(true).build()).build());
        Object[] users = {new InMemoryUserDetailsManager(
                User.withUsername("ada").password("{noop}ada-pw").roles("USER").build())};
        return SecuredServer.start(settings, "test", users, APP,
                http -> http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                        .formLogin(Customizer.withDefaults())
                        .authorizationServer(as -> as.registeredClientRepository(clients)
                                .authorizationService(new InMemoryOAuth2AuthorizationService())
                                .clientSecretEncoder(OAuth2Testing.PLAIN).clock(clock)).build());
    }

    private static Reply push(SecuredServer server, String client, String... pairs) throws Exception {
        return server.call("POST", "/oauth2/par", form(pairs), FORM,
                "Authorization", OAuth2Testing.basic(client, "secret"));
    }

    private static String pushed(SecuredServer server, String client, String verifier) throws Exception {
        Reply reply = push(server, client, "response_type", "code", "redirect_uri", CB,
                "scope", "openid orders:read", "state", "s1",
                "code_challenge", OAuth2Parameters.sha256(verifier), "code_challenge_method", "S256");
        assertEquals(201, reply.status, reply.toString());
        Map answer = json(reply);
        assertEquals(90L, ((Number) answer.get("expires_in")).longValue());
        String uri = (String) answer.get("request_uri");
        assertTrue(uri.startsWith("urn:ietf:params:oauth:request_uri:"), uri);
        return uri;
    }

    private static Reply authorize(SecuredServer server, String url) throws Exception {
        Reply reply = server.get(url, "Accept", "text/html");
        if (reply.status == 302 && "/login".equals(reply.header("Location"))) {
            assertEquals(302, OAuth2Testing.signIn(server, "ada", "ada-pw").status);
            reply = server.get(url, "Accept", "text/html");
        }
        return reply;
    }

    private static String byUri(String client, String uri) {
        return "/oauth2/authorize?" + form("client_id", client, "request_uri", uri);
    }

    @Test
    void aPushedRequestIsRedeemedOnceForACode() throws Exception {
        try (SecuredServer server = start()) {
            String verifier = OAuth2Parameters.random(32);
            String uri = pushed(server, "web", verifier);
            Reply back = authorize(server, byUri("web", uri) + "&scope=evil&redirect_uri=https%3A%2F%2Fevil");
            assertEquals(302, back.status, back.toString());
            assertTrue(back.header("Location").startsWith(CB + "?"), back.header("Location"));
            Map<String, String> answer = query(back.header("Location"));
            assertEquals("s1", answer.get("state"));
            assertNotNull(answer.get("code"));
            Reply token = server.call("POST", "/oauth2/token", form("grant_type", "authorization_code",
                    "code", answer.get("code"), "redirect_uri", CB, "code_verifier", verifier), FORM,
                    "Authorization", OAuth2Testing.basic("web", "secret"));
            assertEquals(200, token.status, token.toString());
            assertEquals("openid orders:read", json(token).get("scope"));
            // Used up.
            Reply again = server.get(byUri("web", uri), "Accept", "text/html");
            assertEquals(400, again.status, again.toString());
        }
    }

    @Test
    void aPushedRequestSurvivesTheConsentPage() throws Exception {
        try (SecuredServer server = start()) {
            String verifier = OAuth2Parameters.random(32);
            String url = byUri("asks", pushed(server, "asks", verifier));
            Reply page = authorize(server, url);
            assertEquals(200, page.status, page.toString());
            String marker = "action=\"";
            int at = page.body.indexOf(marker) + marker.length();
            String action = page.body.substring(at, page.body.indexOf('"', at)).replace("&amp;", "&");
            assertTrue(action.contains("request_uri="), action);
            Reply back = server.call("POST", action, form("_csrf", OAuth2Testing.field(page.body, "_csrf"),
                    "ticket", OAuth2Testing.field(page.body, "ticket"), "decision", "approve",
                    "scope", "orders:read"), FORM);
            assertEquals(302, back.status, back.toString());
            Map<String, String> answer = query(back.header("Location"));
            assertEquals("s1", answer.get("state"));
            Reply token = server.call("POST", "/oauth2/token", form("grant_type", "authorization_code",
                    "code", answer.get("code"), "redirect_uri", CB, "code_verifier", verifier), FORM,
                    "Authorization", OAuth2Testing.basic("asks", "secret"));
            assertEquals(200, token.status, token.toString());
            assertEquals("openid orders:read", json(token).get("scope"));
        }
    }

    @Test
    void aRequestUriIsBoundToItsClientAndExpires() throws Exception {
        try (SecuredServer server = start()) {
            String uri = pushed(server, "web", OAuth2Parameters.random(32));
            assertEquals(400, authorize(server, byUri("other", uri)).status);
            assertEquals(400, authorize(server, byUri("web", uri + "x")).status);
            clock.now += 91_000L;
            assertEquals(400, authorize(server, byUri("web", uri)).status);
        }
    }

    @Test
    void aClientThatMustPushCannotSendItsParametersThroughTheBrowser() throws Exception {
        try (SecuredServer server = start()) {
            String plain = "/oauth2/authorize?" + form("response_type", "code", "client_id", "strict",
                    "redirect_uri", CB, "scope", "openid", "code_challenge",
                    OAuth2Parameters.sha256("v".concat(OAuth2Parameters.random(32))),
                    "code_challenge_method", "S256");
            Reply refused = authorize(server, plain);
            assertEquals(400, refused.status, refused.toString());
            Reply ok = authorize(server, byUri("strict", pushed(server, "strict", OAuth2Parameters.random(32))));
            assertEquals(302, ok.status, ok.toString());
            assertNotNull(query(ok.header("Location")).get("code"));
        }
    }

    @Test
    void theEndpointChecksWhatItIsSent() throws Exception {
        try (SecuredServer server = start()) {
            Reply anonymous = server.call("POST", "/oauth2/par", form("response_type", "code",
                    "client_id", "web", "redirect_uri", CB), FORM);
            assertEquals(401, anonymous.status, anonymous.toString());
            Reply badRedirect = push(server, "web", "response_type", "code", "redirect_uri", "https://evil/cb",
                    "code_challenge", OAuth2Parameters.sha256("x"), "code_challenge_method", "S256");
            assertEquals(400, badRedirect.status);
            assertEquals("invalid_request", json(badRedirect).get("error"));
            Reply nested = push(server, "web", "response_type", "code", "request_uri", "urn:x");
            assertEquals(400, nested.status);
            Reply badScope = push(server, "web", "response_type", "code", "scope", "admin",
                    "code_challenge", OAuth2Parameters.sha256("x"), "code_challenge_method", "S256");
            assertEquals("invalid_scope", json(badScope).get("error"));
            Map m = json(server.get("/.well-known/oauth-authorization-server"));
            assertTrue(String.valueOf(m.get("pushed_authorization_request_endpoint")).endsWith("/oauth2/par"));
            assertEquals(Boolean.FALSE, m.get("require_pushed_authorization_requests"));
        }
    }
}
