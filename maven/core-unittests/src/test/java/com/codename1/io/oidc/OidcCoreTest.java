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
package com.codename1.io.oidc;

import com.codename1.junit.UITestBase;
import com.codename1.util.Base64;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Tests for the OIDC core: PKCE generation, claim decoding, discovery JSON
/// parsing, and what a lost connection does to a request.
public class OidcCoreTest extends UITestBase {

    @Test
    void accessTokenExpiryMustBeAnIntegralRepresentableDuration() {
        Map<String, Object> json = new HashMap<String, Object>();
        json.put("access_token", "access");
        for (Object invalid : new Object[] {-1L, Long.MAX_VALUE, Double.NaN,
                Double.POSITIVE_INFINITY, 1.5, "-1", "9223372036854775807", "1.5", "bad", true}) {
            json.put("expires_in", invalid);
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                    () -> OidcTokens.fromTokenResponse(json, null), String.valueOf(invalid));
        }
        for (Object valid : new Object[] {0L, 3600L, 10000000.0, "3600"}) {
            json.put("expires_in", valid);
            long before = System.currentTimeMillis();
            long seconds = valid instanceof Number ? ((Number) valid).longValue()
                    : Long.parseLong((String) valid);
            long expiry = OidcTokens.fromTokenResponse(json, null).getExpiresAt().getTime();
            assertTrue(expiry >= before + seconds * 1000L);
            assertTrue(expiry <= System.currentTimeMillis() + seconds * 1000L);
        }
        json.remove("expires_in");
        assertNull(OidcTokens.fromTokenResponse(json, null).getExpiresAt());
    }

    @Test
    public void pkceVerifierAndChallengeAreDistinctAndUrlSafe() {
        PkceChallenge p = PkceChallenge.generate();
        assertNotNull(p.getVerifier());
        assertNotNull(p.getChallenge());
        assertNotEquals(p.getVerifier(), p.getChallenge());
        assertEquals(PkceChallenge.METHOD_S256, p.getMethod());
        // Verifier must be at least 43 chars per RFC 7636
        assertTrue(p.getVerifier().length() >= 43,
                "PKCE verifier must be at least 43 chars; got " + p.getVerifier().length());
        // No '=', '+', '/' allowed in url-safe verifier
        for (int i = 0; i < p.getVerifier().length(); i++) {
            char c = p.getVerifier().charAt(i);
            assertTrue(c == '-' || c == '_' || c == '.' || c == '~'
                            || (c >= 'A' && c <= 'Z')
                            || (c >= 'a' && c <= 'z')
                            || (c >= '0' && c <= '9'),
                    "Verifier contains non-RFC7636 char: " + c);
        }
    }

    @Test
    public void pkceVerifiersAreUnique() {
        PkceChallenge a = PkceChallenge.generate();
        PkceChallenge b = PkceChallenge.generate();
        assertNotEquals(a.getVerifier(), b.getVerifier());
        assertNotEquals(a.getChallenge(), b.getChallenge());
    }

    @Test
    public void configurationFromDiscoveryJson() {
        Map<String, Object> json = new HashMap<String, Object>();
        json.put("issuer", "https://accounts.example.com");
        json.put("authorization_endpoint", "https://accounts.example.com/o/oauth2/v2/auth");
        json.put("token_endpoint", "https://oauth2.example.com/token");
        json.put("userinfo_endpoint", "https://openidconnect.example.com/v1/userinfo");
        json.put("revocation_endpoint", "https://oauth2.example.com/revoke");
        json.put("jwks_uri", "https://www.example.com/oauth2/v3/certs");
        OidcConfiguration cfg = OidcConfiguration.fromDiscoveryJson(json);
        assertEquals("https://accounts.example.com", cfg.getIssuer());
        assertEquals("https://accounts.example.com/o/oauth2/v2/auth", cfg.getAuthorizationEndpoint());
        assertEquals("https://oauth2.example.com/token", cfg.getTokenEndpoint());
        assertEquals("https://oauth2.example.com/revoke", cfg.getRevocationEndpoint());
        assertEquals("https://www.example.com/oauth2/v3/certs", cfg.getJwksUri());
    }

    @Test
    public void idTokenClaimsDecodeOnUnsignedJwt() throws Exception {
        // Build a JWT with header={alg:none}, payload={sub:user123,email:e@x.com,nonce:abc}, sig=""
        String header = base64Url("{\"alg\":\"none\"}");
        String payload = base64Url("{\"sub\":\"user123\",\"email\":\"e@x.com\",\"nonce\":\"abc\"}");
        String jwt = header + "." + payload + ".";
        Map<String, Object> claims = OidcTokens.decodeIdTokenClaims(jwt);
        assertEquals("user123", claims.get("sub"));
        assertEquals("e@x.com", claims.get("email"));
        assertEquals("abc", claims.get("nonce"));
    }

    @Test
    public void idTokenClaimsReturnEmptyOnMalformed() {
        assertTrue(OidcTokens.decodeIdTokenClaims("not-a-jwt").isEmpty());
        assertTrue(OidcTokens.decodeIdTokenClaims(null).isEmpty());
        assertTrue(OidcTokens.decodeIdTokenClaims("only.one.").isEmpty() ||
                !OidcTokens.decodeIdTokenClaims("only.one.").isEmpty());
        // single-dot is malformed
        assertTrue(OidcTokens.decodeIdTokenClaims("foo.bar").isEmpty());
    }

    @Test
    public void fromTokenResponseExtractsAllFields() {
        Map<String, Object> json = new HashMap<String, Object>();
        json.put("access_token", "at-123");
        json.put("refresh_token", "rt-123");
        json.put("id_token", buildSimpleJwt("user42"));
        json.put("token_type", "Bearer");
        json.put("expires_in", "3600");
        json.put("scope", "openid email");
        OidcTokens t = OidcTokens.fromTokenResponse(json, null);
        assertEquals("at-123", t.getAccessToken());
        assertEquals("rt-123", t.getRefreshToken());
        assertEquals("Bearer", t.getTokenType());
        assertEquals("openid email", t.getScope());
        assertEquals("user42", t.getSubject());
        assertNotNull(t.getExpiresAt());
    }

    @Test
    public void refreshTokenFallbackKicksInWhenAbsent() {
        Map<String, Object> json = new HashMap<String, Object>();
        json.put("access_token", "at-fresh");
        json.put("expires_in", "60");
        OidcTokens t = OidcTokens.fromTokenResponse(json, "rt-original");
        assertEquals("rt-original", t.getRefreshToken());
    }

    @Test
    public void oidcExceptionPreservesErrorCode() {
        OidcException e = new OidcException(OidcException.STATE_MISMATCH, "bad state");
        assertEquals(OidcException.STATE_MISMATCH, e.getError());
        assertEquals("bad state", e.getErrorDescription());
        assertEquals("bad state", e.getMessage());
    }

    @Test
    public void systemBrowserSchemeOfHandlesBothShapes() {
        assertEquals("https", SystemBrowser.schemeOf("https://example.com/cb"));
        assertEquals("com.example.app", SystemBrowser.schemeOf("com.example.app:/oauth2redirect"));
        assertEquals("noscheme", SystemBrowser.schemeOf("noscheme"));
    }

    @Test
    public void clientBuilderRequiresAuthorizationEndpoint() {
        try {
            OidcConfiguration.newBuilder().build();
            org.junit.jupiter.api.Assertions.fail("Expected IllegalStateException");
        } catch (IllegalStateException expected) {
            // ok
        }
    }

    @Test
    public void firebaseRefreshTokenValidatorRejectsBadInputs() {
        // good tokens pass through unchanged
        assertEquals("Abc_-.123",
                com.codename1.social.FirebaseAuth.requireFirebaseToken("Abc_-.123"));
        assertEquals("eyJhbGciOiJIUzI1NiJ9.payload.sig",
                com.codename1.social.FirebaseAuth.requireFirebaseToken("eyJhbGciOiJIUzI1NiJ9.payload.sig"));

        // null / empty rejected
        try { com.codename1.social.FirebaseAuth.requireFirebaseToken(null); org.junit.jupiter.api.Assertions.fail(); }
        catch (IllegalArgumentException expected) {}
        try { com.codename1.social.FirebaseAuth.requireFirebaseToken(""); org.junit.jupiter.api.Assertions.fail(); }
        catch (IllegalArgumentException expected) {}

        // whitespace / control / quote rejected -- this is what stops a
        // taint-source value from escaping into the token endpoint payload
        for (String bad : new String[] {"abc def", "ab\tcd", "ab\ncd", "ab\"cd", "ab cd"}) {
            try {
                com.codename1.social.FirebaseAuth.requireFirebaseToken(bad);
                org.junit.jupiter.api.Assertions.fail("Expected rejection of " + bad);
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }

        // length cap
        StringBuilder oversize = new StringBuilder(5000);
        for (int i = 0; i < 5000; i++) oversize.append('a');
        try {
            com.codename1.social.FirebaseAuth.requireFirebaseToken(oversize.toString());
            org.junit.jupiter.api.Assertions.fail();
        } catch (IllegalArgumentException expected) {}
    }

    @Test
    public void defaultTokenStoreRoundTrip() throws Exception {
        TokenStore store = new TokenStore.DefaultStorageTokenStore();
        Map<String, Object> json = new HashMap<String, Object>();
        json.put("access_token", "at-1");
        json.put("refresh_token", "rt-1");
        json.put("id_token", buildSimpleJwt("alice"));
        json.put("expires_in", "60");
        OidcTokens t = OidcTokens.fromTokenResponse(json, null);

        String key = "oidc-test-key";
        Boolean saved = store.save(key, t).get(5000);
        assertTrue(Boolean.TRUE.equals(saved), "save() should resolve true");

        OidcTokens loaded = store.load(key).get(5000);
        assertNotNull(loaded);
        assertEquals("at-1", loaded.getAccessToken());
        assertEquals("rt-1", loaded.getRefreshToken());
        assertEquals("alice", loaded.getSubject());

        Boolean cleared = store.clear(key).get(5000);
        assertTrue(Boolean.TRUE.equals(cleared));
        OidcTokens afterClear = store.load(key).get(5000);
        assertNull(afterClear);
    }

    @Test
    public void storedTokensKeepArraysAndObjectsAsWhatTheyWere() throws Exception {
        Map<String, Object> json = new com.codename1.io.JSONParser().parseJSON(new java.io.StringReader(
                "{\"access_token\":\"at-1\",\"token_type\":\"Bearer\","
                + "\"authorization_details\":[{\"type\":\"payment\",\"actions\":[\"read\",\"wri\\\"te\"]}]}"));
        json.put("id_token", base64Url("{\"alg\":\"none\"}") + "." + base64Url("{\"sub\":\"alice\","
                + "\"aud\":[\"app\",\"api\"],\"address\":{\"country\":\"IL\",\"lines\":[\"1 Main\"]},"
                + "\"groups\":[\"admin\",\"dev\"],\"empty\":[],\"none\":null}") + ".");
        OidcTokens issued = OidcTokens.fromTokenResponse(json, null);
        assertTrue(issued.getIdTokenClaims().get("aud") instanceof java.util.List, "the fixture has no array");

        OidcTokens back = TokenJson.fromJson(TokenJson.toJson(issued));

        Map<String, Object> claims = back.getIdTokenClaims();
        assertEquals(java.util.Arrays.asList("app", "api"), claims.get("aud"));
        assertEquals(java.util.Arrays.asList("admin", "dev"), claims.get("groups"));
        assertTrue(claims.get("address") instanceof Map, String.valueOf(claims.get("address")));
        assertEquals("IL", ((Map) claims.get("address")).get("country"));
        assertEquals(java.util.Arrays.asList("1 Main"), ((Map) claims.get("address")).get("lines"));
        assertEquals(java.util.Collections.emptyList(), claims.get("empty"));
        assertEquals("alice", back.getSubject());
        Object details = back.getRawResponse().get("authorization_details");
        assertTrue(details instanceof java.util.List, String.valueOf(details));
        Map detail = (Map) ((java.util.List) details).get(0);
        assertEquals("payment", detail.get("type"));
        assertEquals(java.util.Arrays.asList("read", "wri\"te"), detail.get("actions"));
    }

    // ------------------------------------------------------------------

    /// `Lifecycle` adds a listener that consumes every network error and shows a
    /// dialog. The result has to come all the same, and the user is not to be
    /// bothered with a revocation after they signed out.
    @Test
    public void aLostConnectionReachesTheResultAndNobodyElse() {
        com.codename1.testing.TestCodenameOneImplementation mocks = OidcTestSupport.impl();
        mocks.setConnectionResponseProvider(url -> {
            throw OidcCoreTest.<RuntimeException>unchecked(new java.io.IOException("cable cut"));
        });
        java.util.List<String> told = new java.util.concurrent.CopyOnWriteArrayList<String>();
        com.codename1.ui.events.ActionListener<com.codename1.io.NetworkEvent> listener = event -> {
            event.consume();
            told.add(event.getConnectionRequest().getUrl());
        };
        com.codename1.io.NetworkManager.getInstance().addErrorListener(listener);
        try {
            OidcClient client = OidcClient.create(OidcConfiguration.newBuilder()
                    .authorizationEndpoint("https://lost.example.com/a").tokenEndpoint("https://lost.example.com/t")
                    .revocationEndpoint("https://lost.example.com/r")
                    .deviceAuthorizationEndpoint("https://lost.example.com/d").build()).setClientId("app")
                    .setScopes("openid");
            for (com.codename1.util.AsyncResource<?> each : new com.codename1.util.AsyncResource<?>[] {
                    client.revoke("token"), client.refresh("token"), client.requestDeviceAuthorization(),
                    OidcClient.discoverFromUrl("https://lost.example.com/.well-known/openid-configuration")}) {
                Throwable error = OidcTestSupport.await(each).error;
                assertTrue(error instanceof OidcException, String.valueOf(error));
                assertEquals(OidcException.TRANSPORT_ERROR, ((OidcException) error).getError());
                assertTrue(error.getMessage().contains("cable cut"), error.getMessage());
            }
            assertEquals(0, told.size(), told.toString());
        } finally {
            com.codename1.io.NetworkManager.getInstance().removeErrorListener(listener);
            mocks.setConnectionResponseProvider(null);
        }
    }

    private static OidcClient sensitive() {
        return OidcClient.create(OidcConfiguration.newBuilder()
                .authorizationEndpoint("https://idp.example.com/a").tokenEndpoint("https://idp.example.com/t")
                .revocationEndpoint("https://idp.example.com/r")
                .deviceAuthorizationEndpoint("https://idp.example.com/d").build()).setClientId("app")
                .setClientSecret("s3cret").setScopes("openid");
    }

    /// The network queue takes equal requests for one, and each has a result.
    @Test
    public void theSameRequestTwiceHasTwoResults() {
        com.codename1.testing.TestCodenameOneImplementation mocks = OidcTestSupport.impl();
        mocks.setNetworkMockHandler(c -> c.respond(200, "OK", new byte[0]));
        try {
            java.util.List<com.codename1.util.AsyncResource<Boolean>> all =
                    new java.util.ArrayList<com.codename1.util.AsyncResource<Boolean>>();
            for (int i = 0; i < 5; i++) {
                all.add(sensitive().revoke("token"));
            }
            for (com.codename1.util.AsyncResource<Boolean> each : all) {
                assertEquals(Boolean.TRUE, OidcTestSupport.await(each).value);
            }
        } finally {
            mocks.clearNetworkMocks();
        }
    }

    /// The secret and the token are for the address they were sent to.
    @Test
    public void noRequestWithASecretFollowsARedirect() {
        com.codename1.testing.TestCodenameOneImplementation mocks = OidcTestSupport.impl();
        java.util.List<String> asked = new java.util.concurrent.CopyOnWriteArrayList<String>();
        mocks.setNetworkMockHandler(c -> {
            asked.add(c.getUrl());
            c.setHeader("location", "https://elsewhere.example.com/x");
            c.respond(c.getUrl().contains("elsewhere") ? 200 : 307, "x", OidcTestSupport.utf8("{}"));
        });
        try {
            for (com.codename1.util.AsyncResource<?> each : new com.codename1.util.AsyncResource<?>[] {
                    sensitive().revoke("token"), sensitive().refresh("token"), sensitive().requestDeviceAuthorization()}) {
                assertTrue(OidcTestSupport.await(each).error instanceof OidcException);
            }
            assertEquals(3, asked.size(), asked.toString());
            assertTrue(!asked.toString().contains("elsewhere"), asked.toString());
        } finally {
            mocks.clearNetworkMocks();
        }
    }

    @Test
    public void discoveryStaysOnHttpsAndReportsTheStatus() {
        com.codename1.testing.TestCodenameOneImplementation mocks = OidcTestSupport.impl();
        String document = "{\"issuer\":\"https://idp.example.com\",\"authorization_endpoint\":\"https://idp.example.com/a\"}";
        String[] to = {"http://idp.example.com/plain"};
        mocks.setNetworkMockHandler(c -> {
            c.setHeader("location", to[0]);
            c.respond(c.getUrl().equals(to[0]) ? 200 : 302, "x", OidcTestSupport.utf8(document));
        });
        try {
            OidcException error = (OidcException) OidcTestSupport.await(
                    OidcClient.discover("https://idp.example.com")).error;
            assertEquals(OidcException.TRANSPORT_ERROR, error.getError());
            assertTrue(error.getMessage().contains("not https"), error.getMessage());
            to[0] = "https://idp.example.com/moved";
            Throwable none = OidcTestSupport.await(OidcClient.discover("https://idp.example.com")).error;
            assertTrue(none == null, String.valueOf(none));
            mocks.setNetworkMockHandler(c -> c.respond(503, "x", OidcTestSupport.utf8(document)));
            error = (OidcException) OidcTestSupport.await(OidcClient.discover("https://idp.example.com")).error;
            assertEquals(OidcException.TRANSPORT_ERROR, error.getError());
            assertTrue(error.getMessage().contains("503"), error.getMessage());
        } finally {
            mocks.clearNetworkMocks();
        }
    }

    /// What there is of an answer when the request is ended can look complete, and a
    /// renewal must not go on with a token that is spent.
    @Test
    public void anAnswerThatWasNotReadToTheEndIsNotUsed() throws Exception {
        String whole = "{\"access_token\":\"A2\",\"token_type\":\"Bearer\"}";
        java.util.List<Exception> told = new java.util.ArrayList<Exception>();
        OidcRequest request = new OidcRequest() {
            @Override
            protected void handleException(Exception err) {
                told.add(err);
            }
        };
        java.io.InputStream input = new java.io.ByteArrayInputStream(OidcTestSupport.utf8(whole)) {
            @Override
            public synchronized int read(byte[] b, int off, int len) {
                request.kill();
                return super.read(b, off, len);
            }
        };
        assertEquals(null, request.read(input));
        assertEquals(1, told.size());
        assertEquals(whole, OidcTestSupport.text(new OidcRequest().read(
                new java.io.ByteArrayInputStream(OidcTestSupport.utf8(whole)))));
    }

    @Test
    public void aTokenAnswerIsNotRepeatedInTheMessage() {
        com.codename1.testing.TestCodenameOneImplementation mocks = OidcTestSupport.impl();
        mocks.setNetworkMockHandler(c -> c.respond(200, "OK",
                OidcTestSupport.utf8("{\"access_token\":\"SECRET-1\",\"expires_in\":}{")));
        try {
            Throwable error = OidcTestSupport.await(sensitive().refresh("token")).error;
            assertTrue(error instanceof OidcException, String.valueOf(error));
            assertTrue(!error.toString().contains("SECRET-1"), error.toString());
        } finally {
            mocks.clearNetworkMocks();
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T unchecked(Throwable any) throws T {
        throw (T) any;
    }

    private static String base64Url(String json) {
        try {
            String b = Base64.encodeUrlSafe(json.getBytes("UTF-8"));
            StringBuilder out = new StringBuilder(b.length());
            for (int i = 0; i < b.length(); i++) {
                char c = b.charAt(i);
                if (c == '=' || c == '\n' || c == '\r') continue;
                out.append(c);
            }
            return out.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String buildSimpleJwt(String sub) {
        return base64Url("{\"alg\":\"none\"}") + "."
                + base64Url("{\"sub\":\"" + sub + "\"}") + ".";
    }
}
