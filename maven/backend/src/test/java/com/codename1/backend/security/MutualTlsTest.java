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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.codename1.backend.Base64Url;
import com.codename1.backend.Config;
import com.codename1.backend.Crypto;
import com.codename1.backend.HttpServer;
import com.codename1.backend.security.SecuredServer.Reply;
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.security.oauth2.core.AuthorizationGrantType;
import com.codename1.backend.security.oauth2.core.ClientAuthenticationMethod;
import com.codename1.backend.security.oauth2.core.OAuth2Parameters;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerSettings;
import com.codename1.backend.security.oauth2.server.authorization.ClientSettings;
import com.codename1.backend.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationService;
import com.codename1.backend.security.oauth2.server.authorization.InMemoryRegisteredClientRepository;
import com.codename1.backend.security.oauth2.server.authorization.RegisteredClient;
import com.codename1.backend.security.oauth2.server.authorization.TokenSettings;
import com.codename1.backend.security.pki.Certificate;
import com.codename1.backend.security.pki.DistinguishedName;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/// Mutual-TLS client authentication and certificate-bound access tokens (RFC
/// 8705). The JavaSE runtime terminates no TLS, so the certificate arrives as
/// a TLS-terminating proxy forwards it; the native runtime reads the same
/// accessor from its own handshake.
class MutualTlsTest {
    private static final String FORM = "application/x-www-form-urlencoded";
    private static final String CERT_HEADER = "X-Client-Cert";
    private static final String VERIFY_HEADER = "X-Client-Verify";

    private final byte[] key;
    private final Certificate certificate;
    private final Certificate stranger;

    MutualTlsTest() throws Exception {
        key = Crypto.generateEcKey(Crypto.P256);
        certificate = Certificate.selfSigned(DistinguishedName.parse("CN=acme-client,O=Acme"), key, 30);
        stranger = Certificate.selfSigned(DistinguishedName.parse("CN=someone-else,O=Acme"),
                Crypto.generateEcKey(Crypto.P256), 30);
    }

    private SecuredServer start(boolean trustProxy) throws Exception {
        int port = OAuth2Testing.freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        settings.setProperty(AuthorizationServerSettings.ISSUER, "http://127.0.0.1:" + port);
        settings.setProperty("cn1.server.forwardHeaders", "true");
        settings.setProperty("cn1.server.trustedProxies", trustProxy ? "127.0.0.1" : "10.9.9.9");
        settings.setProperty(Config.CLIENT_CERTIFICATE_HEADER, CERT_HEADER);
        settings.setProperty(Config.CLIENT_CERTIFICATE_VERIFY_HEADER, VERIFY_HEADER);
        String jwks = "{\"keys\":[" + com.codename1.backend.Json.write(
                Jwk.ofPublicKey(certificate.getPublicKey()).toPublicJson()) + "]}";
        InMemoryRegisteredClientRepository clients = new InMemoryRegisteredClientRepository(
                RegisteredClient.withId("1").clientId("pki")
                        .clientAuthenticationMethod(ClientAuthenticationMethod.TLS_CLIENT_AUTH)
                        .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS).scope("orders:read")
                        .clientSettings(ClientSettings.builder()
                                .tlsClientAuthSubjectDn("CN=acme-client,O=Acme").build())
                        .tokenSettings(TokenSettings.builder().x509CertificateBoundAccessTokens(true).build())
                        .build(),
                RegisteredClient.withId("2").clientId("self")
                        .clientAuthenticationMethod(ClientAuthenticationMethod.SELF_SIGNED_TLS_CLIENT_AUTH)
                        .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS).scope("orders:read")
                        .clientSettings(ClientSettings.builder().jwks(jwks).build()).build(),
                RegisteredClient.withId("3").clientId("bound-ref")
                        .clientAuthenticationMethod(ClientAuthenticationMethod.SELF_SIGNED_TLS_CLIENT_AUTH)
                        .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS).scope("orders:read")
                        .clientSettings(ClientSettings.builder().jwks(jwks).introspectAnyToken(true).build())
                        .tokenSettings(TokenSettings.builder().referenceAccessTokens(true)
                                .x509CertificateBoundAccessTokens(true).build()).build());
        return SecuredServer.start(settings, "test", new Object[0],
                request -> HttpServer.Response.text(200, "ok"),
                http -> http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                        // The same process is the resource server, with the
                        // authorization server's own keys.
                        .oauth2ResourceServer(r -> r.jwt(j -> j.jwkSetUri("http://127.0.0.1:" + port
                                + "/oauth2/jwks")))
                        .authorizationServer(as -> as.registeredClientRepository(clients)
                                .authorizationService(new InMemoryOAuth2AuthorizationService()))
                        .build());
    }

    private static String header(Certificate cert) {
        return OAuth2Parameters.encode(cert.toPem());
    }

    private static Reply token(SecuredServer server, String client, String... headers) throws Exception {
        return http(server, "/oauth2/token", form("grant_type", "client_credentials",
                "client_id", client), headers);
    }

    /// Over a real connection from 127.0.0.1: the forwarded certificate is
    /// believed only from a trusted peer, and a request dispatched in process
    /// has none.
    private static Reply http(SecuredServer server, String path, String body, String... headers)
            throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(
                "http://127.0.0.1:" + server.port() + path).openConnection();
        c.setRequestMethod(body == null ? "GET" : "POST");
        for (int iter = 0 ; iter + 1 < headers.length ; iter += 2) {
            c.setRequestProperty(headers[iter], headers[iter + 1]);
        }
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", FORM);
            c.getOutputStream().write(body.getBytes("UTF-8"));
        }
        int status = c.getResponseCode();
        java.io.InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (int n ; in != null && (n = in.read(buffer)) > 0 ; ) {
            out.write(buffer, 0, n);
        }
        return new Reply(status, new String(out.toByteArray(), "UTF-8"), new java.util.ArrayList<String[]>());
    }

    private static Map payload(String jwt) throws Exception {
        int dot = jwt.indexOf('.');
        return com.codename1.backend.Json.parseObject(new String(
                Base64Url.decode(jwt.substring(dot + 1, jwt.indexOf('.', dot + 1))), "UTF-8"));
    }

    @Test
    void aVerifiedCertificateWithTheRegisteredSubjectAuthenticatesAndBindsTheToken() throws Exception {
        try (SecuredServer server = start(true)) {
            Reply ok = token(server, "pki", CERT_HEADER, header(certificate), VERIFY_HEADER, "SUCCESS");
            assertEquals(200, ok.status, ok.toString());
            Map answer = json(ok);
            assertEquals("Bearer", answer.get("token_type"));
            Map cnf = (Map) payload((String) answer.get("access_token")).get("cnf");
            assertEquals(Base64Url.encode(Crypto.sha256(certificate.getEncoded())), cnf.get("x5t#S256"));
            // tls_client_auth trusts the chain, so an unverified one is refused.
            assertEquals(401, token(server, "pki", CERT_HEADER, header(certificate)).status);
            assertEquals(401, token(server, "pki", CERT_HEADER, header(certificate),
                    VERIFY_HEADER, "FAILED:self signed").status);
            assertEquals(401, token(server, "pki", CERT_HEADER, header(stranger),
                    VERIFY_HEADER, "SUCCESS").status, "another subject");
            assertEquals(401, token(server, "pki").status, "no certificate");
            Map metadata = json(http(server, "/.well-known/oauth-authorization-server", null));
            List methods = (List) metadata.get("token_endpoint_auth_methods_supported");
            assertTrue(methods.contains("tls_client_auth") && methods.contains("self_signed_tls_client_auth"));
            assertEquals(Boolean.TRUE, metadata.get("tls_client_certificate_bound_access_tokens"));
        }
    }

    @Test
    void aResourceServerAcceptsABoundTokenOnlyWithItsCertificate() throws Exception {
        try (SecuredServer server = start(true)) {
            String token = (String) json(token(server, "pki", CERT_HEADER, header(certificate),
                    VERIFY_HEADER, "SUCCESS")).get("access_token");
            String bearer = "Bearer " + token;
            assertEquals(200, http(server, "/api", null, "Authorization", bearer,
                    CERT_HEADER, header(certificate)).status);
            assertEquals(401, http(server, "/api", null, "Authorization", bearer).status,
                    "a stolen token without the certificate");
            assertEquals(401, http(server, "/api", null, "Authorization", bearer,
                    CERT_HEADER, header(stranger)).status, "another certificate");
        }
    }

    @Test
    void aSelfSignedCertificateAuthenticatesByItsKey() throws Exception {
        try (SecuredServer server = start(true)) {
            Reply ok = token(server, "self", CERT_HEADER, header(certificate));
            assertEquals(200, ok.status, ok.toString());
            // Not bound unless the client's token settings ask.
            assertNull(payload((String) json(ok).get("access_token")).get("cnf"));
            assertEquals(401, token(server, "self", CERT_HEADER, header(stranger)).status);
        }
    }

    @Test
    void aBoundReferenceTokenIntrospectsWithItsThumbprint() throws Exception {
        try (SecuredServer server = start(true)) {
            Reply ok = token(server, "bound-ref", CERT_HEADER, header(certificate));
            assertEquals(200, ok.status, ok.toString());
            String token = (String) json(ok).get("access_token");
            Reply about = http(server, "/oauth2/introspect", form("token", token,
                    "client_id", "bound-ref"), CERT_HEADER, header(certificate));
            assertEquals(200, about.status, about.toString());
            Map answer = json(about);
            assertEquals(Boolean.TRUE, answer.get("active"));
            assertEquals("Bearer", answer.get("token_type"));
            assertEquals(Base64Url.encode(Crypto.sha256(certificate.getEncoded())),
                    ((Map) answer.get("cnf")).get("x5t#S256"));
        }
    }

    @Test
    void aCertificateFromAPeerThatIsNotATrustedProxyIsIgnored() throws Exception {
        try (SecuredServer server = start(false)) {
            assertEquals(401, token(server, "self", CERT_HEADER, header(certificate)).status);
        }
    }
}
