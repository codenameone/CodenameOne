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
package com.codenameone.office.storage;


import com.codename1.io.Preferences;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CN;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// OneDrive sign-in runs on the device alone: PKCE, a loopback redirect,
/// the code exchanged at the provider, tokens in the vault and never in Preferences.
/// Every provider call is answered by a fake; nothing reaches Microsoft.
@CodenameOneTest
public class ClientOnlySignInTest {
    private static final class Fake implements Http {
        final List<String> calls = new ArrayList<String>();
        final List<String> bodies = new ArrayList<String>();
        final List<Reply> replies = new ArrayList<Reply>();

        Fake answer(int status, String body) throws IOException {
            replies.add(new Reply(status, body.getBytes("UTF-8")));
            return this;
        }

        @Override
        public Reply send(String method, String url, Map<String, String> headers, byte[] body) throws IOException {
            calls.add(method + " " + url);
            bodies.add(body == null ? null : new String(body, "UTF-8"));
            return replies.remove(0);
        }
    }

    private static final class MapVault implements CloudAccounts.Vault {
        final Map<String, String> m = new HashMap<String, String>();

        @Override
        public String get(String key) {
            return m.get(key);
        }

        @Override
        public void set(String key, String value) {
            if (value == null) {
                m.remove(key);
            } else {
                m.put(key, value);
            }
        }
    }

    // a browser that signs in at once: answers with the request's own state
    private static final class Browser extends RedirectCatcher {
        String opened;
        String stateOverride;

        @Override
        public String redirectUri() {
            return "http://127.0.0.1:47811/";
        }

        @Override
        public String await(String authUrl) {
            opened = authUrl;
            String state = InstalledAppAuth.query(authUrl).get("state");
            return "/?code=the-code&state=" + (stateOverride != null ? stateOverride : state);
        }
    }

    @BeforeEach
    public void setUp() {
        CN.setProperty("office.microsoft.clientId", "1a2b3c4d-1111-2222-3333-123456789abc");
        Preferences.delete("office.cloud.microsoft.connected");
    }

    @AfterEach
    public void tearDown() {
        CloudAccounts.use(null, null, null);
        CN.setProperty("office.microsoft.clientId", "");
        Preferences.delete("office.cloud.microsoft.connected");
        Preferences.delete("office.advertised.office.microsoft.clientId");
    }

    @Test
    public void authorizationUrlCarriesPkceStateAndLoopbackRedirect() {
        InstalledAppAuth a = new InstalledAppAuth("https://idp.example/auth", "https://idp.example/token",
                "cid", null, "scope-a scope-b");
        InstalledAppAuth.Pending p = a.begin("http://127.0.0.1:47811/");
        Map<String, String> q = InstalledAppAuth.query(p.getUrl());
        assertEquals("code", q.get("response_type"));
        assertEquals("S256", q.get("code_challenge_method"));
        assertNotNull(q.get("code_challenge"));
        assertEquals("http://127.0.0.1:47811/", q.get("redirect_uri"));
        assertEquals(p.getState(), q.get("state"));
        assertEquals("scope-a scope-b", q.get("scope"));
    }

    @Test
    public void exchangeSendsTheVerifierAndNoSecret() throws IOException {
        InstalledAppAuth a = new InstalledAppAuth("https://idp.example/auth", "https://idp.example/token",
                "cid", null, "s");
        InstalledAppAuth.Pending p = a.begin("http://127.0.0.1:1/");
        String challenge = InstalledAppAuth.query(p.getUrl()).get("code_challenge");
        Fake f = new Fake().answer(200, "{\"access_token\":\"A\",\"refresh_token\":\"R\",\"expires_in\":3600}");
        InstalledAppAuth.Tokens t = a.finish(p, "/?code=c1&state=" + p.getState(), f);
        assertEquals("A", t.getAccess());
        assertEquals("R", t.getRefresh());
        assertTrue(t.getExpiresAt() > System.currentTimeMillis());
        assertEquals("POST https://idp.example/token", f.calls.get(0));
        Map<String, String> form = InstalledAppAuth.query("?" + f.bodies.get(0));
        assertEquals("authorization_code", form.get("grant_type"));
        assertEquals("c1", form.get("code"));
        assertNotNull(form.get("code_verifier"));
        assertFalse(form.get("code_verifier").equals(challenge), "the verifier, not the challenge");
        assertNull(form.get("client_secret"));
    }

    @Test
    public void aForeignStateOrAnErrorIsRefused() {
        InstalledAppAuth a = new InstalledAppAuth("https://idp.example/auth", "https://idp.example/token",
                "cid", null, "s");
        InstalledAppAuth.Pending p = a.begin("http://127.0.0.1:1/");
        Fake none = new Fake();
        IOException e = assertThrows(IOException.class, () -> a.finish(p, "/?code=c&state=forged", none));
        assertTrue(e.getMessage().contains("state"), e.getMessage());
        e = assertThrows(IOException.class, () -> a.finish(p, "/?error=access_denied&state=" + p.getState(), none));
        assertTrue(e.getMessage().contains("access_denied"), e.getMessage());
        assertTrue(none.calls.isEmpty(), "nothing is exchanged");
    }

    @Test
    public void signInKeepsTokensInTheVaultNeverInPreferences() throws Exception {
        // the token, then the account the service names (which also proves the API is on)
        Fake f = new Fake().answer(200, "{\"access_token\":\"ACC\",\"refresh_token\":\"REF\",\"expires_in\":1}")
                .answer(200, "{\"access_token\":\"ACC2\",\"expires_in\":3600}")
                .answer(200, "{\"mail\":\"pat@example.com\"}");
        MapVault v = new MapVault();
        Browser b = new Browser();
        CloudAccounts.use(f, v, b);
        CloudAccounts g = CloudAccounts.microsoft();
        final boolean[] done = new boolean[1];
        final String[] err = new String[1];
        UserInputWait.run(() -> g.signIn(() -> done[0] = true, s -> err[0] = s), () -> done[0] || err[0] != null);
        assertNull(err[0]);
        assertTrue(done[0]);
        assertTrue(b.opened.startsWith("https://login.microsoftonline.com/common/oauth2/v2.0/authorize?"), b.opened);
        assertEquals("select_account", InstalledAppAuth.query(b.opened).get("prompt"));
        assertEquals("REF", v.get("office.cloud.microsoft.refresh"));
        assertNull(Preferences.get("office.cloud.microsoft.token", (String) null));
        assertNull(Preferences.get("office.cloud.microsoft.refresh", (String) null));
        assertTrue(g.isSignedIn());

        // expires_in of one second is inside the leeway: the next call refreshes
        // (the account check right after sign-in already did, so it is not asked again)
        assertEquals("ACC2", g.token());
        Map<String, String> form = InstalledAppAuth.query("?" + f.bodies.get(1));
        assertEquals("refresh_token", form.get("grant_type"));
        assertEquals("REF", form.get("refresh_token"));
        assertEquals("ACC2", g.token(), "fresh token is reused without another call");
        assertEquals(3, f.calls.size());

        g.signOut();
        assertFalse(g.isSignedIn());
        assertNull(v.get("office.cloud.microsoft.refresh"));
    }

    @Test
    public void aStateMismatchFailsTheSignInWithAReason() throws Exception {
        Browser b = new Browser();
        b.stateOverride = "someone-else";
        CloudAccounts.use(new Fake(), new MapVault(), b);
        final String[] err = new String[1];
        UserInputWait.run(() -> CloudAccounts.microsoft().signIn(null, s -> err[0] = s), () -> err[0] != null);
        assertTrue(err[0].contains("state mismatch"), err[0]);
        assertFalse(CloudAccounts.microsoft().isSignedIn());
    }

    @Test
    public void theBuildsClientIdWinsOverAServersAndMissingOneIsNamed() throws Exception {
        Preferences.set("office.advertised.office.microsoft.clientId", "from-server");
        assertEquals("1a2b3c4d-1111-2222-3333-123456789abc", CloudAccounts.microsoft().clientId());
        CN.setProperty("office.microsoft.clientId", "");
        assertEquals("from-server", CloudAccounts.microsoft().clientId());
        Preferences.delete("office.advertised.office.microsoft.clientId");
        assertFalse(CloudAccounts.microsoft().isConfigured());
        final String[] err = new String[1];
        CloudAccounts.microsoft().signIn(null, s -> err[0] = s);
        // no build hint to rebuild with: the guided setup takes it from here
        assertTrue(err[0].contains("client id"), err[0]);
    }

    @Test
    public void loopbackTakesOnlyTheAuthorizationAnswer() {
        assertEquals("/?code=x&state=y", RedirectCatcher.Loopback.target("GET /?code=x&state=y HTTP/1.1"));
        assertNull(RedirectCatcher.Loopback.target("POST / HTTP/1.1"));
        assertFalse(RedirectCatcher.Loopback.deliver("/?code=x"), "nobody is waiting");
        assertEquals("http://127.0.0.1:5000/", new RedirectCatcher.Loopback(5000).redirectUri());
    }

    @Test
    public void aWebBuildRedirectsToThePortsOwnPage() {
        String page = "https://office.example.com/oauth-redirect.html";
        CN.setProperty(com.codename1.io.oidc.SystemBrowser.PLATFORM_REDIRECT_PROPERTY, page);
        try {
            CN.setProperty("office.oauth.redirect", "");
            assertEquals(page, RedirectCatcher.forDevice().redirectUri());
            CN.setProperty("office.oauth.redirect", "http://localhost");
            assertEquals(page, RedirectCatcher.forDevice().redirectUri(), "the loopback default means nothing on the web");
            CN.setProperty("office.oauth.redirect", "com.example.app:/cb");
            assertEquals("com.example.app:/cb", RedirectCatcher.forDevice().redirectUri());
        } finally {
            CN.setProperty(com.codename1.io.oidc.SystemBrowser.PLATFORM_REDIRECT_PROPERTY, "");
            CN.setProperty("office.oauth.redirect", "");
        }
    }

    @Test
    public void legacyPlaintextTokensAreWipedOnFirstUse() {
        Preferences.set("office.cloud.microsoft.token", "old");
        Preferences.set("office.cloud.microsoft.refresh", "old");
        CloudAccounts.microsoft();
        assertNull(Preferences.get("office.cloud.microsoft.token", (String) null));
        assertNull(Preferences.get("office.cloud.microsoft.refresh", (String) null));
    }

    /// Runs `start` on the EDT and waits, pumping it, until `until` holds.
    static final class UserInputWait {
        private UserInputWait() {
        }

        interface Cond {
            boolean holds();
        }

        static void run(Runnable start, Cond until) throws InterruptedException {
            CN.callSerially(start);
            long end = System.currentTimeMillis() + 10000;
            while (!until.holds() && System.currentTimeMillis() < end) {
                Thread.sleep(20);
            }
        }
    }
}
