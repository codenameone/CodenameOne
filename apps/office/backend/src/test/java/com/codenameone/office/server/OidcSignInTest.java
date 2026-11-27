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
package com.codenameone.office.server;

import com.codename1.appkit.server.security.AccountSecurity;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.security.crypto.JwkSet;
import com.codename1.backend.security.oauth2.client.FederatedIdentityRepository;
import com.codename1.backend.security.oauth2.core.OAuth2Parameters;
import com.codename1.backend.security.oauth2.jwt.DefaultJwtEncoder;
import com.codename1.backend.security.oauth2.jwt.JwtClaimsSet;
import com.codename1.backend.security.oauth2.jwt.JwtEncoderParameters;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerKeys;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.DynamicPropertyRegistry;
import com.codename1.backend.test.DynamicPropertySource;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codename1.backend.test.MockResponse;
import com.codenameone.office.server.account.Accounts;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The whole of an OpenID Connect sign-in as a browser makes it, against a
/// stand-in provider on a local port that issues ID tokens signed with a key
/// of its own: the app's authorization request survives the trip, a new
/// person gets an account, and somebody whose address has a password account
/// is linked to it once the password is given.
@BackendTest
class OidcSignInTest {
    private static final String SESSION = "CN1SESSION";
    private static final String CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
    private static final String AUTHORIZE = "/oauth2/authorize?response_type=code&client_id="
            + SecurityConfig.CLIENT_ID + "&redirect_uri="
            + OAuth2Parameters.encode(AccountSecurity.LOOPBACK_REDIRECT)
            + "&scope=openid%20profile&state=s-1&nonce=n-1&code_challenge=" + CHALLENGE
            + "&code_challenge_method=S256";
    private static final Jwk KEY;
    private static final com.sun.net.httpserver.HttpServer PROVIDER;
    /// What the provider's token endpoint answers next.
    private static final Map<String, String> NEXT = Collections.synchronizedMap(
            new HashMap<String, String>());

    static {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            KEY = AuthorizationServerKeys.usable(Jwk.ofPrivateKey(
                    g.generateKeyPair().getPrivate().getEncoded()), "the provider's key");
            PROVIDER = com.sun.net.httpserver.HttpServer.create(new InetSocketAddress(
                    InetAddress.getByName("127.0.0.1"), 0), 0);
            PROVIDER.createContext("/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                while (exchange.getRequestBody().read() >= 0) {
                    // drained
                }
                String at = "http://127.0.0.1:" + PROVIDER.getAddress().getPort();
                String answer = "/jwks".equals(path) ? JwkSet.of(KEY).toJson()
                        : "/token".equals(path) ? NEXT.get("token")
                        : "/.well-known/openid-configuration".equals(path) ? "{\"issuer\":\"" + at
                        + "\",\"authorization_endpoint\":\"https://idp.example.com/authorize\","
                        + "\"token_endpoint\":\"" + at + "/token\",\"jwks_uri\":\"" + at
                        + "/jwks\",\"response_types_supported\":[\"code\"],"
                        + "\"subject_types_supported\":[\"public\"],"
                        + "\"id_token_signing_alg_values_supported\":[\"RS256\"]}" : null;
                byte[] bytes = (answer == null ? "{}" : answer).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(answer == null ? 404 : 200, bytes.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(bytes);
                }
            });
            PROVIDER.start();
        } catch (Exception err) {
            throw new IllegalStateException(err);
        }
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private FederatedIdentityRepository identities;

    @DynamicPropertySource
    static void provider(DynamicPropertyRegistry registry) {
        String at = "http://127.0.0.1:" + PROVIDER.getAddress().getPort();
        String r = "cn1.security.oauth2.client.registration.corp.";
        String p = "cn1.security.oauth2.client.provider.corp.";
        registry.add(r + "client-id", () -> "office-client");
        registry.add(r + "client-secret", () -> "office-secret");
        registry.add(r + "scope", () -> "openid,email");
        registry.add(p + "authorization-uri", () -> "https://idp.example.com/authorize");
        registry.add(p + "token-uri", () -> at + "/token");
        registry.add(p + "jwk-set-uri", () -> at + "/jwks");
        registry.add(p + "issuer-uri", OidcSignInTest::issuer);
    }

    private static String issuer() {
        return "http://127.0.0.1:" + PROVIDER.getAddress().getPort();
    }

    @AfterAll
    static void stop() {
        PROVIDER.stop(0);
    }

    private static MockRequestBuilder browser(MockRequestBuilder request) {
        return request.header("Host", Http.HOST).header("Sec-Fetch-Mode", "navigate")
                .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8");
    }

    private static Map<String, String> query(String location) throws Exception {
        Map<String, String> out = new HashMap<String, String>();
        for (String pair : location.substring(location.indexOf('?') + 1).split("&")) {
            int eq = pair.indexOf('=');
            out.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
        }
        return out;
    }

    private static String path(String location) {
        return location.startsWith("http") ? location.substring(location.indexOf('/', 8))
                : location;
    }

    /// The app's authorization request from a stranger's browser, then the
    /// provider, which signs `email` in as `subject`: the answer to the
    /// provider's callback, in the browser's session.
    private MockResponse signIn(String subject, String email, String[] session) throws Exception {
        MockResponse first = mvc.perform(browser(get(AUTHORIZE))).andReturn().getResponse();
        assertEquals(302, first.getStatus());
        session[0] = first.getCookie(SESSION);
        assertNotNull(session[0]);
        MockResponse start = mvc.perform(browser(get("/oauth2/authorization/corp"))
                .cookie(SESSION, session[0])).andReturn().getResponse();
        assertEquals(302, start.getStatus(), start.getContentAsString());
        Map<String, String> sent = query(start.getHeader("Location"));
        long now = System.currentTimeMillis() / 1000L;
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(issuer())
                .subject(subject).audience("office-client").issuedAt(now).expiresAt(now + 300)
                .claim("nonce", sent.get("nonce")).claim("email", email)
                .claim("email_verified", Boolean.TRUE).build();
        String idToken = new DefaultJwtEncoder(AuthorizationServerKeys.of(
                Collections.singletonList(KEY))).encode(JwtEncoderParameters.from(claims))
                .getTokenValue();
        NEXT.put("token", "{\"access_token\":\"provider-access\",\"token_type\":\"Bearer\","
                + "\"expires_in\":300,\"id_token\":\"" + idToken + "\"}");
        String callback = "/login/oauth2/code/corp?code=provider-code&state="
                + OAuth2Parameters.encode(sent.get("state"));
        MockResponse done = mvc.perform(browser(get(callback)).cookie(SESSION, session[0]))
                .andReturn().getResponse();
        String renewed = done.getCookie(SESSION);
        if (renewed != null) {
            session[0] = renewed;
        }
        return done;
    }

    private void issuesACode(String session) throws Exception {
        String location = mvc.perform(browser(get(AUTHORIZE)).cookie(SESSION, session))
                .andReturn().getResponse().getRedirectedUrl();
        assertNotNull(location);
        assertTrue(location.startsWith(AccountSecurity.LOOPBACK_REDIRECT + "?code="), location);
    }

    @Test
    void aNewPersonGetsAnAccountAndTheAppItsCode() throws Exception {
        String[] session = new String[1];
        MockResponse done = signIn("oidc-sub-1", "oidc-newcomer@corp.example", session);
        assertEquals(302, done.getStatus(), done.getContentAsString());
        assertEquals(AUTHORIZE, path(done.getHeader("Location")));
        issuesACode(session[0]);
        assertEquals("oidc-newcomer@corp.example", identities.findUsername("corp", "oidc-sub-1"));
    }

    @Test
    void aPasswordAccountIsLinkedOnceItsPasswordIsGiven() throws Exception {
        String account = Http.account(accounts, "oidc-linked");
        String[] session = new String[1];
        MockResponse refused = signIn("oidc-sub-2", account, session);
        assertEquals(403, refused.getStatus());
        assertTrue(refused.getContentAsString().indexOf("Link and sign in") > 0);
        assertNull(identities.findUsername("corp", "oidc-sub-2"));
        MockResponse linked = mvc.perform(browser(Http.form("/login", "username", account,
                "password", Http.PASSWORD, FederatedSignIn.LINK_FIELD, "1"))
                .cookie(SESSION, session[0])).andReturn().getResponse();
        assertEquals(302, linked.getStatus(), linked.getContentAsString());
        assertEquals(AUTHORIZE, path(linked.getHeader("Location")));
        assertEquals(account, identities.findUsername("corp", "oidc-sub-2"));

        MockResponse again = signIn("oidc-sub-2", account, session);
        assertEquals(302, again.getStatus(), again.getContentAsString());
        issuesACode(session[0]);
    }
}
