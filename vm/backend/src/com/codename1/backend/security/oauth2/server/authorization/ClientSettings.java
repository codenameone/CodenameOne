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
package com.codename1.backend.security.oauth2.server.authorization;

import java.io.IOException;
import com.codename1.backend.security.pki.DistinguishedName;
import com.codename1.backend.security.oauth2.jose.jws.SignatureAlgorithm;

/// What is asked of one client beyond what OAuth2 asks of every client.
public final class ClientSettings {
    private final boolean requireProofKey;
    private final boolean requireAuthorizationConsent;
    private final String jwkSetUrl;
    private final RemoteClientKeys remoteKeys;
    private final String jwks;
    private final SignatureAlgorithm tokenEndpointAuthenticationSigningAlgorithm;
    private final boolean introspectAnyToken;
    private final boolean requirePushedAuthorizationRequests;
    private final boolean requireDPoP;
    private final String tlsClientAuthSubjectDn;
    private final String tlsClientAuthSanDns;
    private final String tlsClientAuthSanUri;
    private final java.util.Set<String> postLogoutRedirectUris;
    private final String backChannelLogoutUri;
    private final BackChannelLogoutSender logoutSender;

    private ClientSettings(Builder b) {
        this.requireProofKey = b.requireProofKey;
        this.requireAuthorizationConsent = b.requireAuthorizationConsent;
        this.jwkSetUrl = b.jwkSetUrl;
        this.remoteKeys = b.remoteKeys;
        this.jwks = b.jwks;
        this.tokenEndpointAuthenticationSigningAlgorithm = b.tokenEndpointAuthenticationSigningAlgorithm;
        this.introspectAnyToken = b.introspectAnyToken;
        this.requirePushedAuthorizationRequests = b.requirePushedAuthorizationRequests;
        this.requireDPoP = b.requireDPoP;
        this.tlsClientAuthSubjectDn = b.tlsClientAuthSubjectDn;
        this.tlsClientAuthSanDns = b.tlsClientAuthSanDns;
        this.tlsClientAuthSanUri = b.tlsClientAuthSanUri;
        this.postLogoutRedirectUris = java.util.Collections.unmodifiableSet(
                new java.util.LinkedHashSet<String>(b.postLogoutRedirectUris));
        this.backChannelLogoutUri = b.backChannelLogoutUri;
        this.logoutSender = b.logoutSender;
    }

    /// Where the end-session endpoint may send the browser after signing the
    /// user out (OpenID Connect RP-Initiated Logout), compared exactly. Empty
    /// unless set: the endpoint then shows its own page.
    public java.util.Set<String> getPostLogoutRedirectUris() {
        return postLogoutRedirectUris;
    }

    /// Where this server posts a logout token when a user who signed in to
    /// the client signs out here (OpenID Connect Back-Channel Logout 1.0), or
    /// null.
    public String getBackChannelLogoutUri() {
        return backChannelLogoutUri;
    }

    BackChannelLogoutSender logoutSender() {
        return logoutSender;
    }

    public static Builder builder() {
        return new Builder();
    }

    /// Whether the client must use PKCE with the authorization code. A public
    /// client -- one with no secret -- must whatever this says.
    public boolean isRequireProofKey() {
        return requireProofKey;
    }

    /// Whether the user must approve each authorization of this client on a
    /// consent page, which grants only the scopes they approve. False unless
    /// set, and then a client is authorized for the scopes it asks for out of
    /// those it was registered with. A client that registered itself always
    /// asks.
    public boolean isRequireAuthorizationConsent() {
        return requireAuthorizationConsent;
    }

    /// The https address of the client's JSON Web Key Set, whose public keys
    /// verify the assertions a `private_key_jwt` client signs; null when the
    /// keys are given inline with [#getJwks] or the client does not use one.
    public String getJwkSetUrl() {
        return jwkSetUrl;
    }

    /// What opens [#getJwkSetUrl]; null when there is none.
    RemoteClientKeys remoteKeys() {
        return remoteKeys;
    }

    /// The client's public keys as a JSON Web Key Set document, for a
    /// `private_key_jwt` client that publishes no [#getJwkSetUrl]; null for
    /// none.
    public String getJwks() {
        return jwks;
    }

    /// The one algorithm the client's assertions may be signed with; null to
    /// accept RS256, PS256, ES256 and ES384 -- each still only with a key of
    /// its own kind.
    public SignatureAlgorithm getTokenEndpointAuthenticationSigningAlgorithm() {
        return tokenEndpointAuthenticationSigningAlgorithm;
    }

    /// Whether the client may introspect a token issued to any client: what a
    /// resource server is registered with. Otherwise the introspection
    /// endpoint tells a client about its own tokens only, and answers
    /// `"active": false` for the rest. False unless set.
    public boolean isIntrospectAnyToken() {
        return introspectAnyToken;
    }

    /// Whether the client must push its authorization requests (RFC 9126):
    /// the authorization endpoint then refuses one that names no
    /// `request_uri`, so no parameter of the request travels through the
    /// browser. False unless set.
    public boolean isRequirePushedAuthorizationRequests() {
        return requirePushedAuthorizationRequests;
    }

    /// Whether the token endpoint refuses this client a request without a
    /// DPoP proof (RFC 9449), so that every token it gets is bound to its
    /// key. False unless set.
    public boolean isRequireDPoP() {
        return requireDPoP;
    }

    /// The subject a `tls_client_auth` client's certificate must have, as an
    /// RFC 4514 name; compared as names, not as text. Null unless set.
    public String getTlsClientAuthSubjectDn() {
        return tlsClientAuthSubjectDn;
    }

    /// The DNS name a `tls_client_auth` client's certificate must carry as a
    /// subject alternative name. Null unless set.
    public String getTlsClientAuthSanDns() {
        return tlsClientAuthSanDns;
    }

    /// The URI a `tls_client_auth` client's certificate must carry as a
    /// subject alternative name. Null unless set.
    public String getTlsClientAuthSanUri() {
        return tlsClientAuthSanUri;
    }

    /// Builds a [ClientSettings].
    public static final class Builder {
        private boolean requireProofKey;
        private boolean requireAuthorizationConsent;
        private String jwkSetUrl;
        private RemoteClientKeys remoteKeys;
        private String jwks;
        private SignatureAlgorithm tokenEndpointAuthenticationSigningAlgorithm;
        private boolean introspectAnyToken;
        private boolean requirePushedAuthorizationRequests;
        private boolean requireDPoP;
        private String tlsClientAuthSubjectDn;
        private String tlsClientAuthSanDns;
        private String tlsClientAuthSanUri;
        private final java.util.Set<String> postLogoutRedirectUris = new java.util.LinkedHashSet<String>();
        private String backChannelLogoutUri;
        private BackChannelLogoutSender logoutSender;

        Builder() {
        }

        public Builder requireProofKey(boolean requireProofKey) {
            this.requireProofKey = requireProofKey;
            return this;
        }

        /// See [ClientSettings#isRequireAuthorizationConsent].
        public Builder requireAuthorizationConsent(boolean requireAuthorizationConsent) {
            this.requireAuthorizationConsent = requireAuthorizationConsent;
            return this;
        }

        /// See [ClientSettings#getJwkSetUrl]. Must be https, except for a
        /// loopback address used in development.
        public Builder jwkSetUrl(String jwkSetUrl) {
            if (jwkSetUrl != null && !jwkSetUrl.startsWith("https://") && !loopback(jwkSetUrl)) {
                throw new IllegalArgumentException("A client's JWK Set URL must be https: " + jwkSetUrl);
            }
            this.jwkSetUrl = jwkSetUrl;
            this.remoteKeys = jwkSetUrl == null ? null : new WebClientKeys();
            return this;
        }

        /// See [ClientSettings#getJwks].
        public Builder jwks(String jwks) {
            this.jwks = jwks;
            return this;
        }

        /// See [ClientSettings#getTokenEndpointAuthenticationSigningAlgorithm].
        public Builder tokenEndpointAuthenticationSigningAlgorithm(SignatureAlgorithm algorithm) {
            this.tokenEndpointAuthenticationSigningAlgorithm = algorithm;
            return this;
        }

        /// See [ClientSettings#isIntrospectAnyToken].
        public Builder introspectAnyToken(boolean introspectAnyToken) {
            this.introspectAnyToken = introspectAnyToken;
            return this;
        }

        /// See [ClientSettings#isRequirePushedAuthorizationRequests].
        public Builder requirePushedAuthorizationRequests(boolean require) {
            this.requirePushedAuthorizationRequests = require;
            return this;
        }

        /// See [ClientSettings#getTlsClientAuthSubjectDn]. A client is
        /// matched by one of the subject, a DNS name or a URI; setting one
        /// clears the others.
        public Builder tlsClientAuthSubjectDn(String subjectDn) {
            if (subjectDn != null) {
                try {
                    DistinguishedName.parse(subjectDn);
                } catch (IOException bad) {
                    throw new IllegalArgumentException("Not an RFC 4514 name: " + subjectDn, bad);
                }
            }
            this.tlsClientAuthSubjectDn = subjectDn;
            this.tlsClientAuthSanDns = null;
            this.tlsClientAuthSanUri = null;
            return this;
        }

        /// See [ClientSettings#getTlsClientAuthSanDns].
        public Builder tlsClientAuthSanDns(String dnsName) {
            this.tlsClientAuthSubjectDn = null;
            this.tlsClientAuthSanDns = dnsName;
            this.tlsClientAuthSanUri = null;
            return this;
        }

        /// See [ClientSettings#getTlsClientAuthSanUri].
        public Builder tlsClientAuthSanUri(String uri) {
            this.tlsClientAuthSubjectDn = null;
            this.tlsClientAuthSanDns = null;
            this.tlsClientAuthSanUri = uri;
            return this;
        }

        /// See [ClientSettings#isRequireDPoP].
        public Builder requireDPoP(boolean require) {
            this.requireDPoP = require;
            return this;
        }

        /// Adds a URI to [ClientSettings#getPostLogoutRedirectUris].
        public Builder postLogoutRedirectUri(String uri) {
            if (uri == null || uri.indexOf('\r') >= 0 || uri.indexOf('\n') >= 0 || uri.indexOf(' ') >= 0) {
                throw new IllegalArgumentException("Not a usable post-logout redirect URI");
            }
            postLogoutRedirectUris.add(uri);
            return this;
        }

        /// See [ClientSettings#getBackChannelLogoutUri]; https, or http to a
        /// loopback address.
        public Builder backChannelLogoutUri(String uri) {
            if (uri != null && !uri.startsWith("https://") && !loopback(uri)) {
                throw new IllegalArgumentException("A back-channel logout URI must be https: " + uri);
            }
            this.backChannelLogoutUri = uri;
            this.logoutSender = uri == null ? null : new WebBackChannelLogoutSender();
            return this;
        }

        private static boolean loopback(String url) {
            String[] hosts = {"http://localhost", "http://127.0.0.1", "http://[::1]"};
            for (String host : hosts) {
                if (url.startsWith(host) && (url.length() == host.length()
                        || url.charAt(host.length()) == ':' || url.charAt(host.length()) == '/')) {
                    return true;
                }
            }
            return false;
        }

        public ClientSettings build() {
            if (jwkSetUrl != null && jwks != null) {
                throw new IllegalArgumentException("A client has a JWK Set URL or inline keys, not both");
            }
            return new ClientSettings(this);
        }
    }
}
