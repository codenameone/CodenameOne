/*
 * Copyright (c) 2012-2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation. Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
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
package com.codename1.io.oidc;

import com.codename1.io.Util;
import com.codename1.junit.UITestBase;
import com.codename1.testing.TestCodenameOneImplementation;
import com.codename1.util.AsyncResource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.codename1.io.oidc.OidcTestSupport.await;
import static com.codename1.io.oidc.OidcTestSupport.text;
import static com.codename1.io.oidc.OidcTestSupport.tokenJson;
import static com.codename1.io.oidc.OidcTestSupport.utf8;
import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link OidcClient#setLoopbackRedirectUri(String)}: signing in through the
 * default browser with a loopback redirect, against a fake
 * {@link OidcLoopbackRedirect} and the mock network layer.
 */
public class OidcLoopbackTest extends UITestBase {

    private static final String ISSUER = "https://issuer.example.com";
    private static final String AUTH_EP = ISSUER + "/auth";
    private static final String TOKEN_EP = ISSUER + "/token";
    private static final String BOUND = "http://127.0.0.1:53817/oauth2redirect";

    private FakeLoopback loopback;
    private final List<String> tokenRequests = new ArrayList<String>();

    @BeforeEach
    void install() {
        // A connection is kept per URL; another test's token request must not be read here.
        TestCodenameOneImplementation.getInstance().clearConnections();
        tokenRequests.clear();
        loopback = new FakeLoopback();
        SystemBrowser.setLoopbackProvider(loopback);
        TestCodenameOneImplementation.getInstance().setNetworkMockHandler(
                new TestCodenameOneImplementation.NetworkMockHandler() {
                    public void handle(TestCodenameOneImplementation.TestConnection c) {
                        String body = text(c.getOutputData());
                        c.clearRequest();
                        if (c.getUrl().startsWith(TOKEN_EP)) {
                            if (body.length() > 0) {
                                tokenRequests.add(body);
                            }
                            c.respond(200, "OK", utf8(tokenJson("AT", "RT")));
                        } else {
                            c.respond(404, "Not Found", utf8(""));
                        }
                    }
                });
    }

    @AfterEach
    void uninstall() {
        SystemBrowser.setLoopbackProvider(null);
        SystemBrowser.setProvider(null);
        TestCodenameOneImplementation.getInstance().clearNetworkMocks();
        TestCodenameOneImplementation.getInstance().clearConnections();
    }

    private OidcClient client() {
        return OidcClient.create(OidcConfiguration.newBuilder()
                        .issuer(ISSUER)
                        .authorizationEndpoint(AUTH_EP)
                        .tokenEndpoint(TOKEN_EP)
                        .build())
                .setClientId("client-123")
                .setScopes("email")
                .setTokenStore(new OidcTestSupport.MemoryStore())
                .setLoopbackRedirectUri("http://127.0.0.1/oauth2redirect");
    }

    /** The value of {@code name} in a URL's query or a form body. */
    private static String param(String query, String name) {
        int start = query.indexOf('?') + 1;
        for (String pair : query.substring(start).split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(name)) {
                return Util.decode(pair.substring(eq + 1), "UTF-8", true);
            }
        }
        return null;
    }

    @Test
    void theBoundPortIsTheRedirectInBothRequests() {
        OidcTestSupport.Outcome<OidcTokens> r = await(client().authorize());
        assertNull(r.error, String.valueOf(r.error));
        assertEquals("AT", r.value.getAccessToken());
        assertEquals("127.0.0.1", loopback.host);
        assertEquals(0, loopback.port, "no port named: any free port");
        assertEquals("/oauth2redirect", loopback.path);
        assertEquals(BOUND, param(loopback.authUrl, "redirect_uri"));
        assertTrue(loopback.authUrl.startsWith(AUTH_EP + "?"));
        assertEquals(1, tokenRequests.size(), tokenRequests.toString());
        assertEquals(BOUND, param(tokenRequests.get(0), "redirect_uri"),
                "the code is exchanged with the redirect it was issued to");
        assertEquals("the-code", param(tokenRequests.get(0), "code"));
        assertTrue(loopback.closed, "the listener stops once the browser is back");
    }

    @Test
    void aNamedPortIsListenedOn() {
        loopback.bound = "http://localhost:8123/cb";
        OidcClient c = client().setLoopbackRedirectUri("http://localhost:8123/cb");
        assertNull(await(c.authorize()).error);
        assertEquals("localhost", loopback.host);
        assertEquals(8123, loopback.port);
        assertEquals("/cb", loopback.path);
        assertEquals("http://localhost:8123/cb", param(tokenRequests.get(0), "redirect_uri"));
    }

    @Test
    void theStateIsStillChecked() {
        loopback.answer = BOUND + "?code=the-code&state=someone-elses";
        OidcTestSupport.Outcome<OidcTokens> r = await(client().authorize());
        assertEquals(OidcException.STATE_MISMATCH, ((OidcException) r.error).getError());
        assertTrue(tokenRequests.isEmpty(), tokenRequests.toString());
    }

    @Test
    void aBrowserThatNeverComesBackIsCancelled() {
        loopback.answer = null;
        OidcTestSupport.Outcome<OidcTokens> r = await(client().authorize());
        assertEquals(OidcException.USER_CANCELLED, ((OidcException) r.error).getError());
        assertTrue(loopback.closed);
        assertTrue(tokenRequests.isEmpty(), tokenRequests.toString());
    }

    @Test
    void aListenerThatCannotBindIsATransportError() {
        loopback.listenFailure = new IOException("Address already in use");
        OidcTestSupport.Outcome<OidcTokens> r = await(client().authorize());
        OidcException e = (OidcException) r.error;
        assertEquals(OidcException.TRANSPORT_ERROR, e.getError());
        assertTrue(e.getMessage().contains("Address already in use"), e.getMessage());
    }

    @Test
    void cancellingTheSignInStopsTheListener() throws Exception {
        loopback.block = true;
        AsyncResource<OidcTokens> out = client().authorize();
        assertTrue(loopback.waiting.await(5, TimeUnit.SECONDS));
        assertTrue(out.cancel(true));
        assertTrue(loopback.closedLatch.await(5, TimeUnit.SECONDS), "cancel closes the listener");
        assertTrue(tokenRequests.isEmpty(), tokenRequests.toString());
    }

    @Test
    void withoutALoopbackProviderTheRedirectUriIsRequired() {
        SystemBrowser.setLoopbackProvider(null);
        assertFalse(SystemBrowser.isLoopbackAvailable());
        final OidcClient c = client();
        IllegalStateException e = assertThrows(IllegalStateException.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() {
                c.authorize();
            }
        });
        assertEquals("redirectUri is required", e.getMessage());
    }

    @Test
    void anUnsupportedProviderIsNotUsed() {
        loopback.supported = false;
        assertFalse(SystemBrowser.isLoopbackAvailable());
        final OidcClient c = client();
        assertThrows(IllegalStateException.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() {
                c.authorize();
            }
        });
        assertNull(loopback.host, "nothing listened");
    }

    @Test
    void onlyLoopbackAddressesAreAccepted() {
        OidcClient c = client();
        for (String ok : new String[]{"http://127.0.0.1/cb", "http://127.0.0.1:8080/cb", "http://localhost/",
                "http://127.0.0.1", "http://LOCALHOST:1/a/b"}) {
            assertSame(c, c.setLoopbackRedirectUri(ok), ok);
        }
        for (final String bad : new String[]{"https://127.0.0.1/cb", "http://example.com/cb", "http://127.0.0.2/cb",
                "http://127.0.0.1/cb?x=1", "http://127.0.0.1/cb#f", "http://127.0.0.1:0/cb",
                "http://127.0.0.1:99999/cb", "http://127.0.0.1:x/cb", "com.example.app:/cb",
                "http://user@127.0.0.1/cb"}) {
            final OidcClient d = client();
            assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
                public void execute() {
                    d.setLoopbackRedirectUri(bad);
                }
            }, bad);
        }
        assertSame(c, c.setLoopbackRedirectUri(null));
    }

    /** A client that never calls setLoopbackRedirectUri. */
    private OidcClient plainClient(String redirectUri) {
        return OidcClient.create(OidcConfiguration.newBuilder()
                        .issuer(ISSUER)
                        .authorizationEndpoint(AUTH_EP)
                        .tokenEndpoint(TOKEN_EP)
                        .build())
                .setClientId("client-123")
                .setScopes("email")
                .setTokenStore(new OidcTestSupport.MemoryStore())
                .setRedirectUri(redirectUri);
    }

    @Test
    void aCustomSchemeRedirectSignsInThroughTheBrowserByDefault() {
        OidcTestSupport.Outcome<OidcTokens> r = await(plainClient("com.example.app:/oauth2redirect").authorize());
        assertNull(r.error, String.valueOf(r.error));
        assertEquals("AT", r.value.getAccessToken());
        assertEquals("127.0.0.1", loopback.host);
        assertEquals(0, loopback.port);
        assertEquals("/oauth2redirect", loopback.path);
        assertEquals("http://127.0.0.1/oauth2redirect", OidcClient.DEFAULT_LOOPBACK_REDIRECT_URI);
        assertEquals(BOUND, param(loopback.authUrl, "redirect_uri"));
        assertEquals(BOUND, param(tokenRequests.get(0), "redirect_uri"));
    }

    @Test
    void anHttpsRedirectKeepsItsInAppSignIn() {
        FakeNative sheet = new FakeNative();
        SystemBrowser.setProvider(sheet);
        OidcTestSupport.Outcome<OidcTokens> r = await(plainClient("https://app.example.com/callback").authorize());
        assertEquals(OidcException.USER_CANCELLED, ((OidcException) r.error).getError());
        assertNull(loopback.host, "nothing listened");
        assertEquals("https://app.example.com/callback", param(sheet.authUrl, "redirect_uri"));
    }

    @Test
    void nullTurnsTheDefaultOff() {
        FakeNative sheet = new FakeNative();
        SystemBrowser.setProvider(sheet);
        OidcClient c = plainClient("com.example.app:/oauth2redirect").setLoopbackRedirectUri(null);
        OidcTestSupport.Outcome<OidcTokens> r = await(c.authorize());
        assertEquals(OidcException.USER_CANCELLED, ((OidcException) r.error).getError());
        assertNull(loopback.host, "nothing listened");
        assertEquals("com.example.app:/oauth2redirect", param(sheet.authUrl, "redirect_uri"));
    }

    @Test
    void customSchemes() {
        assertTrue(OidcClient.isCustomScheme("com.example.app:/oauth2redirect"));
        assertTrue(OidcClient.isCustomScheme("myapp://cb"));
        assertFalse(OidcClient.isCustomScheme("https://app.example.com/cb"));
        assertFalse(OidcClient.isCustomScheme("HTTP://127.0.0.1/cb"));
        assertFalse(OidcClient.isCustomScheme(null));
        assertFalse(OidcClient.isCustomScheme("no-scheme"));
    }

    /** A native sheet the user dismisses; keeps the URL it was opened at. */
    static final class FakeNative implements OidcBrowserNative {
        volatile String authUrl;

        public boolean isSupported() {
            return true;
        }

        public String startAuthorization(String url, String redirectScheme) {
            authUrl = url;
            return null;
        }
    }

    /** Listens nowhere; answers with the redirect a provider would send. */
    static final class FakeLoopback implements OidcLoopbackRedirect {
        boolean supported = true;
        IOException listenFailure;
        String bound = BOUND;
        /** The redirect the browser comes back with; STATE is replaced by the request's state. */
        String answer = BOUND + "?code=the-code&state=STATE";
        boolean block;
        final CountDownLatch waiting = new CountDownLatch(1);
        final CountDownLatch closedLatch = new CountDownLatch(1);
        volatile boolean closed;
        String host;
        int port = -1;
        String path;
        String authUrl;

        public boolean isSupported() {
            return supported;
        }

        public Listener listen(String host, int port, String path) throws IOException {
            if (listenFailure != null) {
                throw listenFailure;
            }
            this.host = host;
            this.port = port;
            this.path = path;
            return new Listener() {
                public String getRedirectUri() {
                    return bound;
                }

                public String await(String url, long timeoutMillis) throws IOException {
                    authUrl = url;
                    waiting.countDown();
                    if (block) {
                        try {
                            closedLatch.await(10, TimeUnit.SECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        return null;
                    }
                    String a = answer;
                    if (a == null) {
                        return null;
                    }
                    return a.replace("STATE", String.valueOf(param(url, "state")))
                            .replace(BOUND, bound);
                }

                public void close() {
                    closed = true;
                    closedLatch.countDown();
                }
            };
        }
    }
}
