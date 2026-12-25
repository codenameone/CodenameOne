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
import com.codename1.backend.Crypto;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.security.oauth2.client.FederatedIdentityRepository;
import com.codename1.backend.security.oauth2.core.OAuth2Parameters;
import com.codename1.backend.security.pki.Certificate;
import com.codename1.backend.security.pki.DistinguishedName;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.DynamicPropertyRegistry;
import com.codename1.backend.test.DynamicPropertySource;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codename1.backend.test.MockResponse;
import com.codenameone.office.server.account.Accounts;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.Base64;
import java.util.zip.Inflater;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The whole of a SAML sign-in as a browser makes it, against a stand-in
/// identity provider that signs its answers with the JDK's own XML Signature.
///
/// The provider's answer is a POST from its own site, which a browser sends
/// without the `SameSite=Lax` session cookie -- so the tests send it
/// without one too, and only with the `SameSite=None` cookies. A test that
/// kept the session would pass whether the sign-in finds its way back or not.
@BackendTest(properties = {
    "cn1.security.saml2.relyingparty.registration.corp.assertingparty.entity-id="
        + SamlSignInTest.IDP,
    "cn1.security.saml2.relyingparty.registration.corp.assertingparty.singlesignon.url="
        + SamlSignInTest.SSO})
class SamlSignInTest {
    static final String IDP = "https://idp.example.com/metadata";
    static final String SSO = "https://idp.example.com/sso";
    private static final String SESSION = "CN1SESSION";
    private static final String AUTHN = "__Host-cn1_saml2_authn_request";
    private static final String CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
    private static final String AUTHORIZE = "/oauth2/authorize?response_type=code&client_id="
            + SecurityConfig.CLIENT_ID + "&redirect_uri="
            + OAuth2Parameters.encode(AccountSecurity.LOOPBACK_REDIRECT)
            + "&scope=openid%20profile&state=s-1&nonce=n-1&code_challenge=" + CHALLENGE
            + "&code_challenge_method=S256";
    /// The provider's private key, PKCS#8.
    private static final byte[] KEY;
    /// The provider's certificate, where the server's setting reads it.
    private static final File CERTIFICATE;

    static {
        try {
            KEY = Crypto.generateRsaKey(2048);
            Certificate cert = Certificate.selfSigned(
                    DistinguishedName.parse("CN=idp.example.com"), KEY, 30);
            CERTIFICATE = new File(TestFiles.newDirectory("saml-idp"), "idp.crt");
            try (java.io.OutputStream out = new java.io.FileOutputStream(CERTIFICATE)) {
                out.write(cert.toPem().getBytes("US-ASCII"));
            }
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
    static void identityProvider(DynamicPropertyRegistry registry) {
        registry.add("cn1.security.saml2.relyingparty.registration.corp.assertingparty"
                + ".verification.certificate-location", CERTIFICATE::getAbsolutePath);
    }

    private static MockRequestBuilder browser(MockRequestBuilder request) {
        return request.header("Host", Http.HOST).header("Sec-Fetch-Mode", "navigate")
                .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8");
    }

    /// What the server asked the provider: its request's ID, where the
    /// answer goes, and who it is.
    private static final class AuthnRequest {
        String id;
        String acs;
        String issuer;
    }

    private static String attribute(String xml, String name) {
        int at = xml.indexOf(" " + name + "=\"");
        assertTrue(at >= 0, xml);
        at += name.length() + 3;
        return xml.substring(at, xml.indexOf('"', at));
    }

    private static AuthnRequest decode(String location) throws Exception {
        String q = location.substring(location.indexOf("SAMLRequest=") + 12);
        int amp = q.indexOf('&');
        byte[] deflated = Base64.getDecoder().decode(URLDecoder.decode(
                amp < 0 ? q : q.substring(0, amp), "UTF-8"));
        Inflater inflater = new Inflater(true);
        inflater.setInput(deflated);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        while (!inflater.finished()) {
            int n = inflater.inflate(buf);
            if (n == 0 && inflater.needsInput()) {
                break;
            }
            out.write(buf, 0, n);
        }
        String xml = out.toString("UTF-8");
        AuthnRequest r = new AuthnRequest();
        r.id = attribute(xml, "ID");
        r.acs = attribute(xml, "AssertionConsumerServiceURL");
        int at = xml.indexOf("Issuer");
        at = xml.indexOf('>', at) + 1;
        r.issuer = xml.substring(at, xml.indexOf('<', at)).trim();
        return r;
    }

    private static String time(long millis) {
        // computed by hand: the native server has no date formatter with a time zone
        long seconds = Math.floorDiv(millis, 1000L);
        long days = Math.floorDiv(seconds, 86400L);
        long rest = seconds - days * 86400L;
        // Howard Hinnant's civil_from_days
        long z = days + 719468;
        long era = (z >= 0 ? z : z - 146096) / 146097;
        long doe = z - era * 146097;
        long yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
        long doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
        long mp = (5 * doy + 2) / 153;
        long d = doy - (153 * mp + 2) / 5 + 1;
        long m = mp + (mp < 10 ? 3 : -9);
        long y = yoe + era * 400 + (m <= 2 ? 1 : 0);
        return y + "-" + two(m) + "-" + two(d) + "T" + two(rest / 3600) + ":" + two(rest / 60 % 60) + ":"
                + two(rest % 60) + "." + (millis % 1000 + 1000 + "").substring(1) + "Z";
    }

    private static String two(long v) {
        return v < 10 ? "0" + v : String.valueOf(v);
    }

    /// The provider's signed answer to `r`, signing `email` in.
    private static final String DS = "http://www.w3.org/2000/09/xmldsig#";
    private static final String EXC_C14N = "http://www.w3.org/2001/10/xml-exc-c14n#";

    private static String answer(AuthnRequest r, String email) throws Exception {
        long now = System.currentTimeMillis();
        String assertionId = "_a" + System.nanoTime();
        String irt = " InResponseTo=\"" + r.id + "\"";
        // The assertion is written already in exclusive canonical form (its namespace
        // declared on it, attributes in order, no empty-element tags), so what it
        // digests to is computed from these bytes alone -- with no XML library, which
        // the native test binary does not have, and none of the server's code.
        String issuer = "<saml:Issuer>" + IDP + "</saml:Issuer>";
        String rest = "<saml:Subject>"
                + "<saml:NameID Format=\"urn:oasis:names:tc:SAML:1.1:nameid-format:emailAddress\">"
                + email + "</saml:NameID><saml:SubjectConfirmation "
                + "Method=\"urn:oasis:names:tc:SAML:2.0:cm:bearer\"><saml:SubjectConfirmationData"
                + irt + " NotOnOrAfter=\"" + time(now + 300000) + "\" Recipient=\"" + r.acs + "\">"
                + "</saml:SubjectConfirmationData></saml:SubjectConfirmation></saml:Subject>"
                + "<saml:Conditions NotBefore=\"" + time(now - 60000) + "\" NotOnOrAfter=\""
                + time(now + 300000) + "\">"
                + "<saml:AudienceRestriction><saml:Audience>" + r.issuer + "</saml:Audience>"
                + "</saml:AudienceRestriction></saml:Conditions><saml:AuthnStatement "
                + "AuthnInstant=\"" + time(now) + "\" SessionIndex=\"_s1\"><saml:AuthnContext>"
                + "<saml:AuthnContextClassRef>urn:oasis:names:tc:SAML:2.0:ac:classes:"
                + "PasswordProtectedTransport</saml:AuthnContextClassRef></saml:AuthnContext>"
                + "</saml:AuthnStatement></saml:Assertion>";
        String open = "<saml:Assertion xmlns:saml=\"urn:oasis:names:tc:SAML:2.0:assertion\" ID=\""
                + assertionId + "\" IssueInstant=\"" + time(now) + "\" Version=\"2.0\">";
        String digest = Base64.getEncoder().encodeToString(com.codename1.security.Hash.create(
                com.codename1.security.Hash.SHA256).digest((open + issuer + rest).getBytes("UTF-8")));
        String signedInfo = "<ds:SignedInfo xmlns:ds=\"" + DS + "\"><ds:CanonicalizationMethod Algorithm=\""
                + EXC_C14N + "\"></ds:CanonicalizationMethod><ds:SignatureMethod Algorithm=\""
                + "http://www.w3.org/2001/04/xmldsig-more#rsa-sha256\"></ds:SignatureMethod>"
                + "<ds:Reference URI=\"#" + assertionId + "\"><ds:Transforms><ds:Transform Algorithm=\""
                + DS + "enveloped-signature\"></ds:Transform><ds:Transform Algorithm=\"" + EXC_C14N
                + "\"></ds:Transform></ds:Transforms><ds:DigestMethod Algorithm=\""
                + "http://www.w3.org/2001/04/xmlenc#sha256\"></ds:DigestMethod><ds:DigestValue>"
                + digest + "</ds:DigestValue></ds:Reference></ds:SignedInfo>";
        String signature = Base64.getEncoder().encodeToString(
                Crypto.sign(Crypto.RS256, KEY, signedInfo.getBytes("UTF-8")));
        // enveloped after the Issuer, where the schema puts it
        String signed = open + issuer + "<ds:Signature xmlns:ds=\"" + DS + "\">" + signedInfo
                + "<ds:SignatureValue>" + signature + "</ds:SignatureValue></ds:Signature>" + rest;
        String xml = "<samlp:Response xmlns:samlp=\"urn:oasis:names:tc:SAML:2.0:protocol\" "
                + "xmlns:saml=\"urn:oasis:names:tc:SAML:2.0:assertion\" ID=\"_r" + now
                + "\" Version=\"2.0\" IssueInstant=\"" + time(now) + "\" Destination=\"" + r.acs
                + "\"" + irt + "><saml:Issuer>" + IDP + "</saml:Issuer>"
                + "<samlp:Status><samlp:StatusCode "
                + "Value=\"urn:oasis:names:tc:SAML:2.0:status:Success\"/></samlp:Status>"
                + signed + "</samlp:Response>";
        return "SAMLResponse=" + URLEncoder.encode(Base64.getEncoder().encodeToString(
                xml.getBytes("UTF-8")), "UTF-8");
    }

    /// A browser that held a session for the app's authorization request
    /// and has started the SAML sign-in: the cookies the provider's answer
    /// will carry, and the request it answers.
    private final class Started {
        String returnCookie;
        String authnCookie;
        AuthnRequest request;

        Started() throws Exception {
            MockResponse first = mvc.perform(browser(get(AUTHORIZE))).andReturn().getResponse();
            assertEquals(302, first.getStatus());
            String session = first.getCookie(SESSION);
            assertNotNull(session, "the authorization request is kept in a session");
            String start = SecurityConfig.SAML_AUTHENTICATE + "/corp";
            MockResponse remember = mvc.perform(browser(get(start)).cookie(SESSION, session))
                    .andReturn().getResponse();
            assertEquals(302, remember.getStatus());
            assertEquals(start, remember.getHeader("Location"));
            returnCookie = remember.getCookie(SamlReturn.COOKIE);
            assertNotNull(returnCookie);
            MockResponse toIdp = mvc.perform(browser(get(start)).cookie(SESSION, session)
                    .cookie(SamlReturn.COOKIE, returnCookie)).andReturn().getResponse();
            assertEquals(302, toIdp.getStatus());
            String location = toIdp.getHeader("Location");
            assertTrue(location.startsWith(SSO + "?SAMLRequest="), location);
            authnCookie = toIdp.getCookie(AUTHN);
            assertNotNull(authnCookie);
            request = decode(location);
        }

        /// The provider's answer, posted from its site: no session cookie.
        MockResponse answered(String email) throws Exception {
            return mvc.perform(browser(post(new java.net.URI(request.acs).getPath()))
                    .header("Origin", "https://idp.example.com")
                    .contentType("application/x-www-form-urlencoded")
                    .content(answer(request, email))
                    .cookie(AUTHN, authnCookie).cookie(SamlReturn.COOKIE, returnCookie))
                    .andReturn().getResponse();
        }
    }

    private static String path(String location) {
        return location.startsWith("http") ? location.substring(location.indexOf('/', 8))
                : location;
    }

    /// Follows the authorization request in the signed-in session and
    /// answers the code it is issued.
    private String code(String session) throws Exception {
        String location = mvc.perform(browser(get(AUTHORIZE)).cookie(SESSION, session))
                .andReturn().getResponse().getRedirectedUrl();
        assertNotNull(location);
        assertTrue(location.startsWith(AccountSecurity.LOOPBACK_REDIRECT + "?code="), location);
        return location;
    }

    @Test
    void aSamlSignInGoesBackToTheAppsAuthorizationRequest() throws Exception {
        Started started = new Started();
        MockResponse signedIn = started.answered("saml-newcomer@corp.example");
        assertEquals(302, signedIn.getStatus(), signedIn.getContentAsString());
        assertEquals(AUTHORIZE, path(signedIn.getHeader("Location")));
        String session = signedIn.getCookie(SESSION);
        assertNotNull(session, "the sign-in opened a session of its own");
        code(session);
        assertEquals("saml-newcomer@corp.example", identities.findUsername("corp",
                "saml-newcomer@corp.example"));
    }

    @Test
    void aPasswordAccountIsLinkedOnceItsPasswordIsGiven() throws Exception {
        String account = Http.account(accounts, "saml-linked");
        Started started = new Started();
        MockResponse refused = started.answered(account);
        assertEquals(403, refused.getStatus());
        String page = refused.getContentAsString();
        assertTrue(page.indexOf("Link and sign in") > 0, page);
        String session = refused.getCookie(SESSION);
        assertNotNull(session, "the waiting link is kept in a session");
        assertNull(identities.findUsername("corp", account));

        MockResponse wrong = mvc.perform(browser(Http.form("/login", "username", account,
                "password", "not-the-password", FederatedSignIn.LINK_FIELD, "1"))
                .cookie(SESSION, session)).andReturn().getResponse();
        assertEquals(302, wrong.getStatus());
        assertEquals("/login?error", path(wrong.getHeader("Location")));
        assertNull(identities.findUsername("corp", account));

        // The wrong password cost the waiting link nothing; start again.
        started = new Started();
        refused = started.answered(account);
        session = refused.getCookie(SESSION);
        MockResponse linked = mvc.perform(browser(Http.form("/login", "username", account,
                "password", Http.PASSWORD, FederatedSignIn.LINK_FIELD, "1"))
                .cookie(SESSION, session).cookie(SamlReturn.COOKIE, started.returnCookie))
                .andReturn().getResponse();
        assertEquals(302, linked.getStatus(), linked.getContentAsString());
        assertEquals(AUTHORIZE, path(linked.getHeader("Location")));
        assertEquals(account, identities.findUsername("corp", account));

        MockResponse again = new Started().answered(account);
        assertEquals(302, again.getStatus(), again.getContentAsString());
        code(again.getCookie(SESSION));
    }

    @Test
    void theSignInPageInABrowserGoesOnToTheAuthorizationRequest() throws Exception {
        String account = Http.account(accounts, "browser-form");
        MockResponse first = mvc.perform(browser(get(AUTHORIZE))).andReturn().getResponse();
        String session = first.getCookie(SESSION);
        MockResponse refused = mvc.perform(browser(Http.form("/login", "username", account,
                "password", "wrong-password")).cookie(SESSION, session)).andReturn().getResponse();
        assertEquals(302, refused.getStatus());
        assertEquals("/login?error", path(refused.getHeader("Location")));
        MockResponse accepted = mvc.perform(browser(Http.form("/login", "username", account,
                "password", Http.PASSWORD)).cookie(SESSION, session)).andReturn().getResponse();
        assertEquals(302, accepted.getStatus());
        assertEquals(AUTHORIZE, path(accepted.getHeader("Location")));
        String signedIn = accepted.getCookie(SESSION);
        code(signedIn == null ? session : signedIn);

        // The app, which is no browser page, still gets its status.
        MockResponse app = mvc.perform(Http.form("/login", "username", account,
                "password", Http.PASSWORD).header("Host", Http.HOST)).andReturn().getResponse();
        assertEquals(200, app.getStatus());
        assertEquals("{\"signedIn\":true}", app.getContentAsString());
    }
}
