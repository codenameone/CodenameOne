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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.codename1.backend.Base64Url;
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.Config;
import com.codename1.backend.HttpServer;
import com.codename1.backend.Json;
import com.codename1.backend.security.SecuredServer.Reply;
import com.codename1.backend.security.core.userdetails.InMemoryUserDetailsManager;
import com.codename1.backend.security.core.userdetails.User;
import com.codename1.backend.security.oauth2.client.ClientRegistration;
import com.codename1.backend.security.oauth2.client.InMemoryClientRegistrationRepository;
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
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/// OpenID Connect logout: the end-session endpoint (RP-Initiated Logout
/// 1.0), the logout tokens it posts (Back-Channel Logout 1.0), and a relying
/// party that receives them.
class LogoutTest {
    private static final String FORM = "application/x-www-form-urlencoded";
    private static final String REDIRECT = "http://127.0.0.1/cb";
    private static final String AFTER = "https://app.example.com/bye";

    private final LinkedBlockingQueue<String> posted = new LinkedBlockingQueue<String>();
    private String issuer;

    private SecuredServer authorizationServer(String backChannel) throws Exception {
        int port = OAuth2Testing.freePort();
        issuer = "http://127.0.0.1:" + port;
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        settings.setProperty(AuthorizationServerSettings.ISSUER, issuer);
        InMemoryRegisteredClientRepository clients = new InMemoryRegisteredClientRepository(
                RegisteredClient.withId("1").clientId("app")
                        .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                        .redirectUri(REDIRECT).scope("openid")
                        .clientSettings(ClientSettings.builder().postLogoutRedirectUri(AFTER)
                                .backChannelLogoutUri(backChannel == null ? null : issuer + backChannel).build()).build(),
                RegisteredClient.withId("2").clientId("rs").clientSecret(OAuth2Testing.PLAIN.encode("rs-secret"))
                        .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                        .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS).scope("api")
                        .clientSettings(ClientSettings.builder().introspectAnyToken(true).build()).build());
        Object[] users = {new InMemoryUserDetailsManager(
                User.withUsername("ada").password("{noop}ada-pw").roles("USER").build())};
        ClientRegistration acme = ClientRegistration.withRegistrationId("acme").clientId("app")
                .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}").scope("openid")
                .authorizationUri(issuer + "/oauth2/authorize").tokenUri(issuer + "/oauth2/token")
                .jwkSetUri(issuer + "/oauth2/jwks").issuerUri(issuer).build();
        // One backend per process: this server is the provider, the relying
        // party that signs in with it, and the endpoint logout tokens go to.
        return SecuredServer.start(settings, "test", users, request -> {
            if ("/bcl".equals(request.getTarget())) {
                posted.add(request.getBody() == null ? "" : request.getBody());
            }
            return HttpServer.Response.text(200, "home");
        }, http -> http.authorizeHttpRequests(auth -> auth.requestMatchers("/bcl").permitAll()
                        .anyRequest().authenticated())
                        .csrf(c -> c.ignoringRequestMatchers("/bcl"))
                        .formLogin(Customizer.withDefaults())
                        .oauth2Login(o -> o.clientRegistrationRepository(
                                new InMemoryClientRegistrationRepository(acme)))
                        .oidcLogout(o -> o.backChannel(Customizer.withDefaults()).clientInitiated(null))
                        .authorizationServer(as -> as.registeredClientRepository(clients)
                                .authorizationService(new InMemoryOAuth2AuthorizationService())
                                .clientSecretEncoder(OAuth2Testing.PLAIN))
                        .build());
    }

    /// Signs ada in through the authorization endpoint and answers her ID token.
    private static String idToken(SecuredServer server) throws Exception {
        return (String) tokens(server).get("id_token");
    }

    /// The token response of a signed-in authorization code flow; `headers`
    /// go on the token request.
    private static Map tokens(SecuredServer server, String... headers) throws Exception {
        String verifier = OAuth2Parameters.random(32);
        String url = "/oauth2/authorize?" + form("response_type", "code", "client_id", "app",
                "redirect_uri", REDIRECT, "scope", "openid", "state", "s", "nonce", "n",
                "code_challenge", OAuth2Parameters.sha256(verifier), "code_challenge_method", "S256");
        Reply reply = server.get(url, "Accept", "text/html");
        if (reply.status == 302 && "/login".equals(reply.header("Location"))) {
            assertEquals(302, OAuth2Testing.signIn(server, "ada", "ada-pw").status);
            reply = server.get(url, "Accept", "text/html");
        }
        assertEquals(302, reply.status, reply.toString());
        String code = query(reply.header("Location")).get("code");
        Reply tokens = server.call("POST", "/oauth2/token", form("grant_type", "authorization_code",
                "client_id", "app", "code", code, "redirect_uri", REDIRECT, "code_verifier", verifier), FORM,
                headers);
        assertEquals(200, tokens.status, tokens.toString());
        return json(tokens);
    }

    static Map claims(String jwt) throws Exception {
        int dot = jwt.indexOf('.');
        return Json.parseObject(new String(Base64Url.decode(jwt.substring(dot + 1, jwt.indexOf('.', dot + 1))),
                "UTF-8"));
    }

    @Test
    void theEndSessionEndpointNeedsAHintAndARegisteredRedirect() throws Exception {
        try (SecuredServer server = authorizationServer(null)) {
            String id = idToken(server);
            assertNotNull(claims(id).get("sid"), "the ID token names the session");
            assertEquals(400, server.get("/connect/logout").status);
            assertEquals(400, server.get("/connect/logout?" + form("id_token_hint", id + "x")).status);
            // An access token is signed by the same keys and is still no hint:
            // anybody's own would otherwise sign a victim out.
            String access = (String) tokens(server).get("access_token");
            assertEquals(400, server.get("/connect/logout?" + form("id_token_hint", access)).status);
            // And the other way round: an ID token is no access token.
            Map about = json(server.call("POST", "/oauth2/introspect", form("token", id), FORM,
                    "Authorization", OAuth2Testing.basic("rs", "rs-secret")));
            assertEquals(Boolean.FALSE, about.get("active"), about.toString());
            assertEquals(Boolean.TRUE, json(server.call("POST", "/oauth2/introspect", form("token", access), FORM,
                    "Authorization", OAuth2Testing.basic("rs", "rs-secret"))).get("active"));
            assertEquals(400, server.get("/connect/logout?" + form("id_token_hint", id,
                    "post_logout_redirect_uri", "https://evil.example.com/")).status);
            assertEquals(400, server.get("/connect/logout?" + form("id_token_hint", id,
                    "client_id", "other")).status);
            Reply out = server.get("/connect/logout?" + form("id_token_hint", id,
                    "post_logout_redirect_uri", AFTER, "state", "st"));
            assertEquals(302, out.status, out.toString());
            assertEquals(AFTER + "?state=st", out.header("Location"));
            // The session is gone: the authorization endpoint asks again.
            Reply again = server.get("/oauth2/authorize?" + form("response_type", "code", "client_id", "app",
                    "redirect_uri", REDIRECT, "scope", "openid", "code_challenge",
                    OAuth2Parameters.sha256("v"), "code_challenge_method", "S256"), "Accept", "text/html");
            assertEquals("/login", again.header("Location"), again.toString());
            Map metadata = json(server.get("/.well-known/openid-configuration"));
            assertEquals(issuer + "/connect/logout", metadata.get("end_session_endpoint"));
            assertEquals(Boolean.TRUE, metadata.get("backchannel_logout_supported"));
        }
    }

    @Test
    void userInfoHonoursADPoPBinding() throws Exception {
        try (SecuredServer server = authorizationServer(null)) {
            Jwk key = DPoPTest.key();
            long now = System.currentTimeMillis() / 1000L;
            Map answer = tokens(server, "DPoP", DPoPTest.proof(key, "POST", issuer + "/oauth2/token", null,
                    now, "dpop+jwt", OAuth2Parameters.random(8)));
            String token = (String) answer.get("access_token");
            assertEquals("DPoP", answer.get("token_type"));
            assertEquals(401, server.get("/userinfo", "Authorization", "Bearer " + token).status,
                    "a stolen bound token as a bearer token");
            Reply ok = server.get("/userinfo", "Authorization", "DPoP " + token, "DPoP",
                    DPoPTest.proof(key, "GET", issuer + "/userinfo", token, now, "dpop+jwt",
                            OAuth2Parameters.random(8)));
            assertEquals(200, ok.status, ok.toString());
        }
    }

    @Test
    void signingOutPostsALogoutTokenThatTheRelyingPartyAccepts() throws Exception {
        {
            String token;
            String sid;
            try (SecuredServer server = authorizationServer("/bcl")) {
                String id = idToken(server);
                sid = (String) claims(id).get("sid");
                assertEquals(200, server.get("/connect/logout?" + form("id_token_hint", id)).status);
                String body = posted.poll(10, TimeUnit.SECONDS);
                assertNotNull(body, "no logout token was posted");
                token = OAuth2Parameters.parse(body).get("logout_token");
                Map c = claims(token);
                assertEquals(sid, c.get("sid"));
                assertEquals("ada", c.get("sub"));
                assertEquals(issuer, c.get("iss"));
                assertTrue(((Map) c.get("events")).containsKey(
                        "http://schemas.openid.net/event/backchannel-logout"));
                assertNull(c.get("nonce"));
                {
                    SecuredServer rp = server;
                    String path = "/logout/connect/back-channel/acme";
                    assertEquals(200, rp.call("POST", path, form("logout_token", token), FORM).status);
                    assertEquals(400, rp.call("POST", path, form("logout_token", token), FORM).status,
                            "a replayed token");
                    assertEquals(400, rp.call("POST", path, form("logout_token", "a.b.c"), FORM).status);
                    assertEquals(400, rp.call("POST", "/logout/connect/back-channel/nobody",
                            form("logout_token", token), FORM).status);
                }
            }
        }
    }
}
