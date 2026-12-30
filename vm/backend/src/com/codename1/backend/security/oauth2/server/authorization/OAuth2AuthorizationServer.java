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

import com.codename1.backend.security.pki.DistinguishedName;
import com.codename1.backend.security.pki.Certificate;
import com.codename1.backend.Base64;
import com.codename1.backend.Base64Url;
import com.codename1.backend.Crypto;
import com.codename1.backend.HttpServer;
import com.codename1.backend.HttpSession;
import com.codename1.backend.Json;
import com.codename1.backend.security.Authentication;
import com.codename1.backend.security.LogoutHandler;
import com.codename1.backend.security.oauth2.core.OAuth2TokenValidator;
import com.codename1.backend.security.oauth2.core.OAuth2TokenValidatorResult;
import com.codename1.backend.security.Clock;
import com.codename1.backend.security.GrantedAuthority;
import com.codename1.backend.security.InsufficientAuthenticationException;
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.security.crypto.JwkSet;
import com.codename1.backend.security.crypto.JwkSource;
import com.codename1.backend.security.crypto.PasswordEncoder;
import com.codename1.backend.security.oauth2.core.AuthorizationGrantType;
import com.codename1.backend.security.oauth2.core.ClientAuthenticationMethod;
import com.codename1.backend.security.oauth2.core.OAuth2ErrorCodes;
import com.codename1.backend.security.oauth2.core.OAuth2Parameters;
import com.codename1.backend.security.oauth2.jose.jws.JwsAlgorithm;
import com.codename1.backend.security.oauth2.jose.jws.SignatureAlgorithm;
import com.codename1.backend.security.oauth2.jwt.DefaultJwtDecoder;
import com.codename1.backend.security.oauth2.jwt.JwsHeader;
import com.codename1.backend.security.oauth2.jwt.Jwt;
import com.codename1.backend.security.oauth2.jwt.JwtClaimsSet;
import com.codename1.backend.security.oauth2.jwt.JwtDecoder;
import com.codename1.backend.security.oauth2.jwt.JwtEncoder;
import com.codename1.backend.security.oauth2.jwt.JwtEncoderParameters;
import com.codename1.backend.security.oauth2.jwt.JwtException;
import com.codename1.backend.security.ratelimit.RateLimiter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The endpoints of an authorization server, each a method that takes a
/// request and answers it. The chain's filters decide which request goes to
/// which; see [com.codename1.backend.security.AuthorizationServerConfigurer],
/// which is also where every rule these endpoints apply is described.
public final class OAuth2AuthorizationServer {
    /// The letters of a user code: twenty consonants, so that a code spells no
    /// word and none of its letters is mistaken for another or for a digit.
    static final String USER_CODE_ALPHABET = "BCDFGHJKLMNPQRSTVWXZ";
    private static final int USER_CODE_LENGTH = 8;
    private static final long DEVICE_POLL_INTERVAL_SECONDS = 5;
    private static final long PURGE_INTERVAL_MILLIS = 60000;
    private static final long PURGE_GRACE_MILLIS = 600000;
    private static final long REUSE_GRACE_MILLIS = 10000;
    /// Session attribute holding the last completed credential check, in epoch seconds.
    public static final String AUTH_TIME = "cn1.security.oauth2.authTime";
    /// Session attribute holding how the last completed credential check was
    /// made: RFC 8176 method names separated by spaces, such as `pwd otp mfa`.
    /// A grant made in the session carries them as its `amr` attribute, and the
    /// ID token as its `amr` claim, so a resource server can tell a passkey
    /// sign-in from a password one. A token customizer copies the attribute
    /// into an access token that needs it.
    public static final String AUTH_METHODS = "cn1.security.oauth2.authMethods";
    private static final String DEVICE_TICKET = "cn1.security.oauth2.deviceTicket";
    /// Session attribute holding the consent question this server last put to
    /// the session's user: its ticket and a digest of who and which request.
    private static final String CONSENT_TICKET = "cn1.security.oauth2.consentTicket";
    /// How many consent questions one session may have waiting at once.
    private static final int MAX_PENDING_CONSENTS = 8;
    private static final int MAX_REGISTERED_REDIRECTS = 5;
    private static final int MAX_CLIENT_NAME = 100;
    /// The attribute of a grant that holds the resource servers it is for.
    private static final String RESOURCE = "resource";
    private static final String[] FORM_PARAMETERS = {"client_id", "client_secret", "grant_type",
        "code", "redirect_uri", "code_verifier", "refresh_token", "device_code", "scope",
        "resource", "token", "token_type_hint", "client_assertion", "client_assertion_type"};

    private final AuthorizationServerSettings settings;
    private final String fixedIssuer;
    private boolean issuerRequired;
    private final String defaultAudience;
    private volatile RedirectUriValidator redirectUriValidator; // NOPMD AvoidUsingVolatile - replaced by configuration, read by request threads
    private volatile PrincipalAttributes principalAttributes; // NOPMD AvoidUsingVolatile - replaced by configuration, read by request threads
    private final RegisteredClientRepository clients;
    private final OAuth2AuthorizationService authorizations;
    private final JwkSource keys;
    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    // Verifies an id_token_hint: signed here, at any age.
    private final JwtDecoder hintDecoder;
    private final PasswordEncoder secrets;
    private final OAuth2TokenCustomizer customizer;
    private final OidcUserInfoMapper userInfo;
    private final RateLimiter verificationLimiter;
    private final Clock clock;
    private final Attempts attempts;
    private final ClientAssertionVerifier assertions;
    private static final String DPOP_JKT = "cn1.oauth2.dpop.jkt";
    private static final String ISSUER = "cn1.oauth2.issuer";
    private static final String DPOP_PROOF = "cn1.oauth2.dpop.proof";
    // A row naming the key a refresh token is bound to, under a hash derived
    // from the refresh token's own. It lives until its grant is removed:
    // expiring before a kept refresh token would unbind it.
    private static final String DPOP_BINDING = "dpop_binding";
    private static final long FOREVER = Long.MAX_VALUE / 4;
    // Its replay cache is this process's: a proof replayed to another node
    // behind a balancer is caught only by its one-minute window.
    private final com.codename1.backend.security.oauth2.jwt.DPoPProofVerifier dpop;
    private long purgedAt;
    private ClientRegistrationPolicy registration;
    private AuthorizationConsentPolicy consent;
    private String consentPage;

    /// @param fixedIssuer the issuer, or null to read it off each request: a
    /// development profile only
    /// @param defaultAudience the `aud` of an access token whose request named
    /// no `resource`; null for the issuer
    /// @param secrets what client secrets were encoded with; null when no
    /// client has one
    /// @param verificationLimiter what bounds wrong user codes; null to count
    /// in this process
    /// @param verificationAttempts how many user codes one user may try in a
    /// window, when this process counts
    /// @param verificationWindowSeconds the length of that window
    public OAuth2AuthorizationServer(AuthorizationServerSettings settings, String fixedIssuer,
            String defaultAudience, RegisteredClientRepository clients, OAuth2AuthorizationService authorizations,
            JwkSource keys, JwtEncoder encoder, PasswordEncoder secrets,
            OAuth2TokenCustomizer customizer, OidcUserInfoMapper userInfo,
            RateLimiter verificationLimiter, int verificationAttempts,
            long verificationWindowSeconds, Clock clock) {
        if (settings == null || clients == null || authorizations == null || keys == null
                || encoder == null) {
            throw new IllegalArgumentException("The settings, the clients, the authorizations, "
                    + "the keys and an encoder are required");
        }
        this.settings = settings;
        this.fixedIssuer = fixedIssuer;
        this.defaultAudience = defaultAudience != null ? defaultAudience
                : settings.getDefaultAudience();
        this.clients = clients;
        this.authorizations = authorizations;
        this.keys = keys;
        this.encoder = encoder;
        this.secrets = secrets;
        this.customizer = customizer;
        this.userInfo = userInfo;
        this.verificationLimiter = verificationLimiter;
        this.attempts = new Attempts(verificationAttempts, verificationWindowSeconds * 1000L);
        this.clock = clock == null ? Clock.SYSTEM : clock;
        this.assertions = new ClientAssertionVerifier(authorizations, this.clock);
        this.dpop = new com.codename1.backend.security.oauth2.jwt.DPoPProofVerifier(this.clock, null);
        // Tokens of this server's own, read back at the user info and
        // revocation endpoints: under the two algorithms it signs with, and
        // only with a key of the algorithm's kind.
        DefaultJwtDecoder own = DefaultJwtDecoder.withJwkSource(keys).jwsAlgorithms(
                new JwsAlgorithm[] {SignatureAlgorithm.RS256, SignatureAlgorithm.ES256}).build();
        // Access tokens only (this server types them at+jwt): its ID tokens
        // are signed by the same keys, carry no grant to check and are never
        // bound, and must not introspect as live bearer tokens.
        own.setAcceptedTypes(false, "at+jwt");
        this.decoder = own;
        DefaultJwtDecoder hints = DefaultJwtDecoder.withJwkSource(keys).jwsAlgorithms(
                new JwsAlgorithm[] {SignatureAlgorithm.RS256, SignatureAlgorithm.ES256}).build();
        hints.setJwtValidator(new AnyTime());
        // ID tokens only: this server types its access tokens at+jwt, and one
        // of those (anybody's own) must not pass as a hint that signs a
        // browser out.
        hints.setAcceptedTypes(false, "JWT");
        this.hintDecoder = hints;
        // Off until clientRegistration(...) turns it on; every use checks it.
        this.registration = null;
    }

    /// Turns on client registration (RFC 7591) at
    /// [AuthorizationServerSettings#getClientRegistrationEndpoint], governed
    /// by `policy`; see [ClientRegistrationPolicy] for what a registered
    /// client may be. Registered clients are saved in the repository, so it
    /// must be one that keeps them somewhere other than this process: a
    /// repository that answers [RegisteredClientRepository#findAll] with a
    /// list -- the in-memory one -- is refused, since every stranger's client
    /// would then be kept in memory for as long as the process runs.
    ///
    /// Call before the server answers its first request.
    public void clientRegistration(ClientRegistrationPolicy policy) {
        if (policy == null) {
            this.registration = null;
            return;
        }
        if (clients.findAll() != null) {
            throw new IllegalStateException("Client registration needs a RegisteredClientRepository "
                    + "that keeps clients outside this process, such as "
                    + "JdbcRegisteredClientRepository; "
                    + clients.getClass().getName() + " would keep every registered client in "
                    + "memory");
        }
        Set<String> allowed = policy.allowedScopes();
        if (allowed == null || allowed.isEmpty()) {
            throw new IllegalStateException("The ClientRegistrationPolicy must name the scopes a "
                    + "registered client may be given");
        }
        this.registration = policy;
    }

    /// Replaces the check of an authorization request's `redirect_uri`; see
    /// [RedirectUriValidator]. Null restores the built-in one.
    public void redirectUriValidator(RedirectUriValidator validator) {
        this.redirectUriValidator = validator;
    }

    /// Records facts about the signed-in principal on each authorization it grants; see
    /// [PrincipalAttributes]. Null records none.
    public void principalAttributes(PrincipalAttributes attributes) {
        this.principalAttributes = attributes;
    }

    /// Asks the user to approve an authorization when `policy` says so, as
    /// well as for every client whose
    /// [ClientSettings#isRequireAuthorizationConsent] is set, and shows
    /// `page` to do it instead of the built-in one.
    ///
    /// `page`, when given, is a path or address the browser is sent to with
    /// the query parameters `client_id`, `scope` (the scopes asked for,
    /// separated by spaces), `ticket` and `action`. The page posts a form to
    /// `action` -- with the session's CSRF token, as any post in the chain --
    /// carrying `ticket`, `decision` (`approve` or `deny`) and one `scope`
    /// field per approved scope (a field may also hold several, separated by
    /// spaces). The grant carries the approved scopes that were asked for and
    /// nothing else; the scopes of a request that asked for some, with none
    /// approved, are a denial.
    ///
    /// @param policy which authorizations to ask about; null for only the
    /// clients that require it
    /// @param page the consent page; null for the built-in one
    public void authorizationConsent(AuthorizationConsentPolicy policy, String page) {
        // The ticket travels to the page in its query string, so the page is
        // this server's own path or an https address: never plain http, where
        // the ticket could be read on the way, and never a "//host" path,
        // which a browser reads as another origin.
        if (page != null && (page.length() == 0 || page.indexOf('#') >= 0 || page.startsWith("//")
                || !(page.startsWith("/") || page.startsWith("https://")))) {
            throw new IllegalArgumentException("The consent page must be a path or an https "
                    + "address without a fragment: " + page);
        }
        this.consent = policy;
        this.consentPage = page;
    }

    public AuthorizationServerSettings getSettings() {
        return settings;
    }

    // ------------------------------------------------------------ dispatching

    /// Answers a request to one of the endpoints that need no signed-in user:
    /// the token, revocation, device authorization, JWK Set, user info and
    /// metadata endpoints.
    ///
    /// @param path the request's path
    /// @return the answer, or null when `path` is none of them
    public HttpServer.Response handle(HttpServer.Request request, String path) {
        try {
            if (path.equals(settings.getTokenEndpoint())) {
                return token(request);
            }
            if (path.equals(settings.getJwkSetEndpoint())) {
                return jwks(request);
            }
            if (path.equals(settings.getTokenRevocationEndpoint())) {
                return revoke(request);
            }
            if (path.equals(settings.getTokenIntrospectionEndpoint())) {
                return introspect(request);
            }
            if (path.equals(settings.getPushedAuthorizationRequestEndpoint())) {
                return pushAuthorizationRequest(request);
            }
            if (path.equals(settings.getDeviceAuthorizationEndpoint())) {
                return deviceAuthorization(request);
            }
            if (path.equals(settings.getEndSessionEndpoint())) {
                return endSession(request);
            }
            if (path.equals(settings.getOidcUserInfoEndpoint())) {
                return userInfo(request);
            }
            if (registration != null && path.equals(settings.getClientRegistrationEndpoint())) {
                return register(request);
            }
            if ("/.well-known/openid-configuration".equals(path)
                    || "/.well-known/oauth-authorization-server".equals(path)) {
                return metadata(request);
            }
            return null;
        } catch (Refusal refusal) {
            return refusal.response();
        } catch (IllegalStateException failed) {
            // The store, or the keys: nothing the client can do anything about,
            // and nothing it should read.
            System.err.println("cn1: the authorization server could not answer " + path + ": "
                    + failed.getMessage());
            return error(500, OAuth2ErrorCodes.SERVER_ERROR, "The server could not answer", null);
        }
    }

    /// Whether `path` is an endpoint a user must be signed in for: the
    /// authorization endpoint or the device verification page.
    public boolean isUserEndpoint(String path) {
        return path.equals(settings.getAuthorizationEndpoint())
                || path.equals(settings.getDeviceVerificationEndpoint());
    }

    /// Whether a request is refused while no issuer is known, instead of taking
    /// the address it was made to; for every profile but a development one.
    public void setIssuerRequired(boolean required) {
        issuerRequired = required;
    }

    /// The request's issuer: the configured one, or on a development profile
    /// without one, the address the request was made to. Everything checked
    /// against the issuer (assertion and proof audiences, hint issuers) is
    /// only as fixed as this: a production profile refuses to start without
    /// a configured issuer or a source of one, and refuses the request while the
    /// source has no answer, so the Host header names it only in development.
    /// One request has one issuer, however often it is asked for.
    String issuer(HttpServer.Request request) {
        Object known = request.getAttribute(ISSUER);
        if (known instanceof String) {
            return (String) known;
        }
        String found = findIssuer(request);
        request.setAttribute(ISSUER, found);
        return found;
    }

    private String findIssuer(HttpServer.Request request) {
        AuthorizationServerSettings.IssuerSource source = settings.getIssuerSource();
        if (source != null) {
            String now = source.issuer();
            if (now != null && now.length() > 0) {
                return now;
            }
        } else if (fixedIssuer != null) {
            return fixedIssuer;
        }
        if (issuerRequired) {
            throw new Refusal(503, OAuth2ErrorCodes.SERVER_ERROR, "This server has no address yet");
        }
        String host = request.getHeader("Host");
        if (host == null || host.length() == 0 || host.length() > 255) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST, "The request names no host");
        }
        for (int iter = 0 ; iter < host.length() ; iter++) {
            char c = host.charAt(iter);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '.' || c == ':' || c == '[' || c == ']')) {
                throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST,
                        "The request names no host");
            }
        }
        return (request.isSecure() ? "https://" : "http://") + host;
    }

    // --------------------------------------------------------------- metadata

    private HttpServer.Response metadata(HttpServer.Request request) {
        requireMethod(request, "GET");
        String issuer = issuer(request);
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("issuer", issuer);
        m.put("authorization_endpoint", issuer + settings.getAuthorizationEndpoint());
        m.put("token_endpoint", issuer + settings.getTokenEndpoint());
        m.put("jwks_uri", issuer + settings.getJwkSetEndpoint());
        m.put("userinfo_endpoint", issuer + settings.getOidcUserInfoEndpoint());
        m.put("revocation_endpoint", issuer + settings.getTokenRevocationEndpoint());
        m.put("device_authorization_endpoint", issuer + settings.getDeviceAuthorizationEndpoint());
        if (registration != null) {
            m.put("registration_endpoint", issuer + settings.getClientRegistrationEndpoint());
        }
        m.put("response_types_supported", list("code"));
        m.put("response_modes_supported", list("query"));
        m.put("grant_types_supported", list("authorization_code", "refresh_token",
                "client_credentials", AuthorizationGrantType.DEVICE_CODE.getValue()));
        m.put("subject_types_supported", list("public"));
        List<Object> algorithms = new ArrayList<Object>();
        for (Jwk key : signingKeys()) {
            String algorithm = AuthorizationServerKeys.algorithm(key);
            if (algorithm != null && !algorithms.contains(algorithm)) {
                algorithms.add(algorithm);
            }
        }
        m.put("id_token_signing_alg_values_supported", algorithms);
        // RegisteredClientRepository cannot enumerate every client's custom scopes.
        // Omit the optional member rather than advertise an incomplete scope list.
        m.put("end_session_endpoint", issuer + settings.getEndSessionEndpoint());
        m.put("backchannel_logout_supported", Boolean.TRUE);
        m.put("backchannel_logout_session_supported", Boolean.TRUE);
        m.put("dpop_signing_alg_values_supported", list("RS256", "PS256", "ES256", "ES384"));
        m.put("token_endpoint_auth_methods_supported", list("client_secret_basic",
                "client_secret_post", "private_key_jwt", "tls_client_auth",
                "self_signed_tls_client_auth", "none"));
        m.put("tls_client_certificate_bound_access_tokens", Boolean.TRUE);
        m.put("token_endpoint_auth_signing_alg_values_supported", ASSERTION_ALGORITHMS);
        m.put("revocation_endpoint_auth_methods_supported", list("client_secret_basic",
                "client_secret_post", "private_key_jwt", "tls_client_auth",
                "self_signed_tls_client_auth", "none"));
        m.put("revocation_endpoint_auth_signing_alg_values_supported", ASSERTION_ALGORITHMS);
        m.put("introspection_endpoint", issuer + settings.getTokenIntrospectionEndpoint());
        m.put("pushed_authorization_request_endpoint", issuer
                + settings.getPushedAuthorizationRequestEndpoint());
        m.put("require_pushed_authorization_requests",
                Boolean.valueOf(settings.isRequirePushedAuthorizationRequests()));
        m.put("introspection_endpoint_auth_methods_supported", list("client_secret_basic",
                "client_secret_post", "private_key_jwt"));
        m.put("introspection_endpoint_auth_signing_alg_values_supported", ASSERTION_ALGORITHMS);
        m.put("code_challenge_methods_supported", list("S256"));
        m.put("claims_supported", list("sub", "iss", "aud", "exp", "iat", "auth_time", "amr", "nonce",
                "at_hash", "preferred_username", "name", "email", "email_verified"));
        m.put("authorization_response_iss_parameter_supported", Boolean.TRUE);
        Map<String, Object> headers = new LinkedHashMap<String, Object>();
        return new HttpServer.Response(200, "application/json", OAuth2Parameters.utf8(
                Json.write(m)), headers);
    }

    private static final List<Object> ASSERTION_ALGORITHMS = Collections.unmodifiableList(
            list("RS256", "PS256", "ES256", "ES384"));

    private static List<Object> list(String... values) {
        List<Object> out = new ArrayList<Object>();
        for (String value : values) {
            out.add(value);
        }
        return out;
    }

    private List<Jwk> signingKeys() {
        try {
            return keys.getKeys();
        } catch (IOException err) {
            throw new IllegalStateException("The signing keys could not be read: "
                    + err.getMessage(), err);
        }
    }

    private HttpServer.Response jwks(HttpServer.Request request) {
        requireMethod(request, "GET");
        List<Jwk> all = signingKeys();
        return new HttpServer.Response(200, "application/json", OAuth2Parameters.utf8(
                JwkSet.of(all.toArray(new Jwk[all.size()])).toJson()));
    }

    // ---------------------------------------------------- the client, proven

    /// Who a request to the token, revocation or device endpoint is from.
    ///
    /// @param endpoint the path of the endpoint asked, which a client
    /// assertion may name as its audience
    private RegisteredClient authenticateClient(HttpServer.Request request, String endpoint) {
        requireEndpointForm(request);
        String header = request.getHeader("Authorization");
        String assertionType = formParam(request, "client_assertion_type");
        String assertion = formParam(request, "client_assertion");
        boolean basic = header != null && header.regionMatches(true, 0, "Basic ", 0, 6);
        if (assertionType != null || assertion != null) {
            // RFC 7523 section 3: one way of authenticating per request, so an
            // assertion beside a secret or a Basic header is refused rather
            // than one of them silently preferred.
            if (basic || formParam(request, "client_secret") != null) {
                throw invalidClient(false);
            }
            return authenticateByAssertion(request, endpoint, assertionType, assertion);
        }
        String id;
        String secret = null;
        ClientAuthenticationMethod method;
        if (basic) {
            byte[] decoded = Base64.decode(header.substring(6).trim());
            String pair = decoded == null ? "" : OAuth2Parameters.string(decoded);
            int colon = pair.indexOf(':');
            id = colon < 0 ? null : OAuth2Parameters.decode(pair.substring(0, colon));
            secret = colon < 0 ? null : OAuth2Parameters.decode(pair.substring(colon + 1));
            if (id == null || secret == null || id.length() == 0) {
                throw invalidClient(true);
            }
            method = ClientAuthenticationMethod.CLIENT_SECRET_BASIC;
        } else {
            id = formParam(request, "client_id");
            secret = formParam(request, "client_secret");
            if (id == null || id.length() == 0) {
                throw invalidClient(false);
            }
            if (secret == null) {
                RegisteredClient byCertificate = authenticateByCertificate(request, id);
                if (byCertificate != null) {
                    return byCertificate;
                }
            }
            method = secret == null ? ClientAuthenticationMethod.NONE
                    : ClientAuthenticationMethod.CLIENT_SECRET_POST;
        }
        RegisteredClient client = clients.findByClientId(id);
        if (client == null || !client.getClientAuthenticationMethods().contains(method)) {
            throw invalidClient(basic);
        }
        if (!ClientAuthenticationMethod.NONE.equals(method)) {
            if (secrets == null) {
                // Nothing to check a secret with, which the start-up said. A
                // secret that cannot be checked is one that was not proven.
                throw invalidClient(basic);
            }
            if (client.getClientSecret() == null
                    || !secrets.matches(secret, client.getClientSecret())) {
                throw invalidClient(basic);
            }
        }
        return client;
    }

    /// RFC 8705 section 2: the client named by `client_id`, when it
    /// authenticates with a TLS client certificate and the connection has
    /// the right one. Null for a client that does not, so that it is
    /// authenticated as before; a client that does is refused without one.
    private RegisteredClient authenticateByCertificate(HttpServer.Request request, String id) {
        RegisteredClient client = clients.findByClientId(id);
        if (client == null) {
            return null;
        }
        Set<ClientAuthenticationMethod> methods = client.getClientAuthenticationMethods();
        boolean issued = methods.contains(ClientAuthenticationMethod.TLS_CLIENT_AUTH);
        boolean selfSigned = methods.contains(ClientAuthenticationMethod.SELF_SIGNED_TLS_CLIENT_AUTH);
        if (!issued && !selfSigned) {
            return null;
        }
        Certificate certificate = certificate(request.getPeerCertificate());
        if (certificate != null) {
            if (certificate.isValidAt(clock.currentTimeMillis())
                    && ((issued && request.isPeerCertificateVerified()
                    && matchesRegistration(client.getClientSettings(), certificate))
                    || (selfSigned && assertions.holdsKey(client, certificate.getPublicKey())))) {
                return client;
            }
        }
        if (methods.contains(ClientAuthenticationMethod.NONE)) {
            return null;
        }
        throw invalidClient(false);
    }

    /// The parsed certificate, or null for none or one that is not X.509.
    private static Certificate certificate(byte[] der) {
        if (der == null) {
            return null;
        }
        try {
            return Certificate.decode(der);
        } catch (IOException unreadable) {
            return null;
        }
    }

    /// The one name a `tls_client_auth` client was registered with, held to
    /// its certificate. A client registered with none matches nothing.
    private static boolean matchesRegistration(ClientSettings settings, Certificate certificate) {
        if (settings.getTlsClientAuthSubjectDn() != null) {
            try {
                return DistinguishedName.parse(settings.getTlsClientAuthSubjectDn())
                        .equals(certificate.getSubject());
            } catch (IOException unparsable) {
                return false;
            }
        }
        if (settings.getTlsClientAuthSanDns() != null) {
            return certificate.getDnsNames().contains(settings.getTlsClientAuthSanDns());
        }
        return settings.getTlsClientAuthSanUri() != null
                && certificate.getUris().contains(settings.getTlsClientAuthSanUri());
    }

    private RegisteredClient authenticateByAssertion(HttpServer.Request request, String endpoint,
                                                     String assertionType, String assertion) {
        if (!ClientAssertionVerifier.JWT_BEARER.equals(assertionType) || assertion == null) {
            throw invalidClient(false);
        }
        String id = ClientAssertionVerifier.claimedClient(assertion);
        String named = formParam(request, "client_id");
        if (id == null || (named != null && !named.equals(id))) {
            throw invalidClient(false);
        }
        RegisteredClient client = clients.findByClientId(id);
        if (client == null || !client.getClientAuthenticationMethods()
                .contains(ClientAuthenticationMethod.PRIVATE_KEY_JWT)) {
            throw invalidClient(false);
        }
        String issuer = issuer(request);
        List<String> audiences = new ArrayList<String>();
        audiences.add(issuer);
        audiences.add(issuer + settings.getTokenEndpoint());
        audiences.add(issuer + endpoint);
        if (!assertions.verify(client, assertion, audiences)) {
            throw invalidClient(false);
        }
        return client;
    }

    private static Refusal invalidClient(boolean basic) {
        Refusal refusal = new Refusal(401, OAuth2ErrorCodes.INVALID_CLIENT,
                "Client authentication failed");
        if (basic) {
            refusal.header("WWW-Authenticate", "Basic realm=\"oauth2\"");
        }
        return refusal;
    }

    // ------------------------------------------------- the authorization endpoint

    /// Answers the authorization endpoint for a browser whose user is
    /// `authentication`.
    ///
    /// The client and the redirect address are checked before anything else,
    /// and a request that fails either is answered here, with a 400: an error
    /// is sent to a redirect address only once that address is known to be the
    /// client's own.
    ///
    /// - `InsufficientAuthenticationException`: when nobody is signed in and
    /// the request is a browser's, so that the chain sends it to sign in and
    /// back
    ///
    /// @param authentication who is signed in; null for nobody
    public HttpServer.Response authorize(HttpServer.Request request,
                                         Authentication authentication) {
        return authorize(request, authentication, null, null);
    }

    /// [#authorize(HttpServer.Request, Authentication)], told the CSRF token
    /// the built-in consent page's forms must carry.
    ///
    /// @param csrfParameter the name of the CSRF form field, or null
    /// @param csrfToken its value
    public HttpServer.Response authorize(HttpServer.Request request,
            Authentication authentication, String csrfParameter, String csrfToken) {
        try {
            return authorizeChecked(request, authentication, csrfParameter, csrfToken);
        } catch (Refusal refusal) {
            return refusal.response();
        } catch (IllegalStateException failed) {
            System.err.println("cn1: the authorization endpoint could not answer: "
                    + failed.getMessage());
            return error(500, OAuth2ErrorCodes.SERVER_ERROR, "The server could not answer", null);
        }
    }

    private HttpServer.Response authorizeChecked(HttpServer.Request request,
            Authentication authentication, String csrfParameter, String csrfToken) {
        // A POST is an answer to the consent page, and is the same request
        // again: every parameter below is read from, and checked in, the
        // query it posts to -- the form carries only the answer.
        boolean consentAnswer = "POST".equals(request.getMethod());
        if (!consentAnswer && !"GET".equals(request.getMethod())) {
            throw new Refusal(405, OAuth2ErrorCodes.INVALID_REQUEST, "This endpoint takes GET, "
                    + "and POST for an answer to its consent page").header("Allow", "GET, POST");
        }
        String query = query(request);
        Map<String, String> sent = OAuth2Parameters.parse(query);
        String clientId = sent.get("client_id");
        RegisteredClient client = clientId == null ? null : clients.findByClientId(clientId);
        if (client == null) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST, "Unknown client_id");
        }
        long now = clock.currentTimeMillis();
        String requestUri = sent.get("request_uri");
        if (requestUri != null) {
            // RFC 9126 section 4: the pushed parameters are the request; any
            // others beside request_uri and client_id are ignored. It stays
            // usable until a code is issued for it (or it expires), because a
            // sign-in and a consent page each bring the browser back here.
            String[] pushed = authorizations.findTokenData(OAuth2AuthorizationService.PUSHED_REQUEST,
                    OAuth2Parameters.sha256(requestUri), now);
            Map<String, String> stored = pushed == null ? null : OAuth2Parameters.parse(pushed[0]);
            if (stored == null || !clientId.equals(stored.get("client_id"))) {
                throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST,
                        "The request_uri is unknown, used or expired, or another client's");
            }
            query = pushed[0];
            sent = stored;
        } else if (settings.isRequirePushedAuthorizationRequests()
                || client.getClientSettings().isRequirePushedAuthorizationRequests()) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST,
                    "This client must push its authorization request and send its request_uri");
        }
        String asked = sent.get("redirect_uri");
        String redirectUri = asked;
        if (redirectUri == null && client.getRedirectUris().size() == 1) {
            redirectUri = client.getRedirectUris().iterator().next();
        }
        if (redirectUri == null || !redirectAllowed(client, redirectUri)) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST,
                    "The redirect_uri is not one the client registered");
        }
        // From here on the address is the client's: errors go back to it.
        String state = sent.get("state");
        String issuer = issuer(request);
        if (!client.getAuthorizationGrantTypes().contains(
                AuthorizationGrantType.AUTHORIZATION_CODE)) {
            return redirectError(redirectUri, state, issuer, OAuth2ErrorCodes.UNAUTHORIZED_CLIENT,
                    "The client may not use the authorization code grant");
        }
        if (!"code".equals(sent.get("response_type"))) {
            return redirectError(redirectUri, state, issuer,
                    OAuth2ErrorCodes.UNSUPPORTED_RESPONSE_TYPE, "response_type must be code");
        }
        Set<String> scopes = OAuth2Parameters.scopes(sent.get("scope"));
        if (!client.getScopes().containsAll(scopes)) {
            return redirectError(redirectUri, state, issuer, OAuth2ErrorCodes.INVALID_SCOPE,
                    "A scope asked for is not one the client was registered with");
        }
        List<String> resources;
        try {
            resources = resources(client, OAuth2Parameters.values(query, "resource"));
        } catch (Refusal target) {
            return redirectError(redirectUri, state, issuer, OAuth2ErrorCodes.INVALID_TARGET,
                    target.description);
        }
        String challenge = sent.get("code_challenge");
        String challengeMethod = sent.get("code_challenge_method");
        if (challenge == null) {
            if (client.isPublic() || client.getClientSettings().isRequireProofKey()) {
                return redirectError(redirectUri, state, issuer, OAuth2ErrorCodes.INVALID_REQUEST,
                        "This client must send a code_challenge (PKCE)");
            }
        } else if (!"S256".equals(challengeMethod) || !isChallenge(challenge)) {
            // "plain" is refused, and so is leaving the method out, which
            // RFC 7636 reads as plain.
            return redirectError(redirectUri, state, issuer, OAuth2ErrorCodes.INVALID_REQUEST,
                    "code_challenge_method must be S256, with a 43 character challenge");
        }
        Set<String> prompts = OAuth2Parameters.scopes(sent.get("prompt"));
        if (prompts.contains("none") && prompts.size() > 1) {
            return redirectError(redirectUri, state, issuer, OAuth2ErrorCodes.INVALID_REQUEST,
                    "prompt=none cannot be combined with another prompt");
        }
        long maxAge = -1;
        String maxAgeParameter = sent.get("max_age");
        if (maxAgeParameter != null) {
            try {
                maxAge = Long.parseLong(maxAgeParameter);
                if (maxAge < 0) {
                    throw new NumberFormatException("negative max_age");
                }
            } catch (NumberFormatException invalid) {
                return redirectError(redirectUri, state, issuer, OAuth2ErrorCodes.INVALID_REQUEST,
                        "max_age must be a nonnegative integer");
            }
        }
        HttpSession session = request.getSession(false);
        Object authenticatedAt = session == null ? null : session.getAttribute(AUTH_TIME);
        boolean tooOld = maxAge >= 0 && (maxAge == 0 || !(authenticatedAt instanceof Number)
                || now / 1000L - ((Number) authenticatedAt).longValue() > maxAge);
        if (prompts.contains("login") || tooOld) {
            // The endpoint cannot silently reuse the current authentication, nor
            // redirect the same prompt=login request in an endless login loop.
            // Tell the RP that it must arrange a fresh credential check.
            return redirectError(redirectUri, state, issuer, OAuth2ErrorCodes.LOGIN_REQUIRED,
                    "Fresh authentication is required");
        }
        if (authentication == null) {
            if (prompts.contains("none")) {
                return redirectError(redirectUri, state, issuer, OAuth2ErrorCodes.LOGIN_REQUIRED,
                        "Nobody is signed in");
            }
            String accept = request.getHeader("Accept");
            if (accept == null || accept.indexOf("text/html") < 0) {
                // A program, which cannot use a login page: told so directly.
                throw new Refusal(401, OAuth2ErrorCodes.LOGIN_REQUIRED, "Nobody is signed in");
            }
            throw new InsufficientAuthenticationException(
                    "Full authentication is required to authorize a client");
        }
        if (consentAnswer || needsConsent(client, scopes, authentication)) {
            String digest = OAuth2Parameters.sha256(authentication.getName() + "\n"
                    + query(request));
            if (!consentAnswer) {
                if (prompts.contains("none")) {
                    return redirectError(redirectUri, state, issuer, "consent_required",
                            "The user has to approve this client");
                }
                String ticket = OAuth2Parameters.random(32);
                // One attribute per ticket: two authorizations pending in one
                // session (two tabs, two clients) each keep their own question.
                HttpSession asking = request.getSession(true);
                asking.setAttribute(CONSENT_TICKET + "." + ticket, digest);
                // At most MAX_PENDING_CONSENTS questions wait in one session, the
                // oldest dropped first, so unanswered pages cannot grow it forever.
                Object order = asking.getAttribute(CONSENT_TICKET);
                List<String> pending = new ArrayList<String>();
                if (order instanceof String && ((String) order).length() > 0) {
                    // No String.split on the compiled runtime: walk the spaces.
                    String all = (String) order;
                    int from = 0;
                    while (from <= all.length()) {
                        int space = all.indexOf(' ', from);
                        int end = space < 0 ? all.length() : space;
                        if (end > from) {
                            pending.add(all.substring(from, end));
                        }
                        from = end + 1;
                    }
                }
                pending.add(ticket);
                while (pending.size() > MAX_PENDING_CONSENTS) {
                    asking.removeAttribute(CONSENT_TICKET + "." + pending.remove(0));
                }
                StringBuilder joined = new StringBuilder();
                for (String t : pending) {
                    joined.append(joined.length() == 0 ? "" : " ").append(t);
                }
                asking.setAttribute(CONSENT_TICKET, joined.toString());
                return askConsent(request, client, scopes, redirectUri, ticket, authentication,
                        csrfParameter, csrfToken);
            }
            String answer = form(request);
            String ticket = OAuth2Parameters.parse(answer).get("ticket");
            HttpSession held = request.getSession(false);
            Object question = held == null || ticket == null ? null
                    : held.getAttribute(CONSENT_TICKET + "." + ticket);
            if (question != null) {
                // Once, right or wrong: a ticket cannot be tried twice.
                held.removeAttribute(CONSENT_TICKET + "." + ticket);
                // And out of the order, so an answered question stops counting
                // toward the cap of waiting ones.
                Object order = held.getAttribute(CONSENT_TICKET);
                if (order instanceof String) {
                    String rest = (" " + order + " ").replace(" " + ticket + " ", " ").trim();
                    held.setAttribute(CONSENT_TICKET, rest);
                }
            }
            // The ticket is 32 random bytes, single use and bound to this user
            // and this exact request: it is found by its own value, and what it
            // holds must be the digest of who is answering and which request.
            if (!(question instanceof String) || !question.equals(digest)) {
                throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST, "This is not an answer to "
                        + "a consent question this server asked; start the sign-in again");
            }
            if (!"approve".equals(OAuth2Parameters.parse(answer).get("decision"))) {
                return redirectError(redirectUri, state, issuer, OAuth2ErrorCodes.ACCESS_DENIED,
                        "The user denied access");
            }
            Set<String> ticked = new java.util.HashSet<String>();
            for (String field : OAuth2Parameters.values(answer, "scope")) {
                ticked.addAll(OAuth2Parameters.scopes(field));
            }
            // In the order asked for; openid is the sign-in itself, which the
            // page shows as given.
            Set<String> approved = new LinkedHashSet<String>();
            for (String scope : scopes) {
                if ("openid".equals(scope) || ticked.contains(scope)) {
                    approved.add(scope);
                }
            }
            if (!scopes.isEmpty() && approved.isEmpty()) {
                return redirectError(redirectUri, state, issuer, OAuth2ErrorCodes.ACCESS_DENIED,
                        "The user approved none of the scopes asked for");
            }
            scopes = approved;
        }
        Map<String, Object> attributes = new LinkedHashMap<String, Object>();
        attributes.put("redirect_uri", redirectUri);
        attributes.put("redirect_uri_sent", Boolean.valueOf(asked != null));
        if (challenge != null) {
            attributes.put("code_challenge", challenge);
        }
        String nonce = sent.get("nonce");
        if (nonce != null) {
            attributes.put("nonce", nonce);
        }
        long authTime = authTime(request);
        if (authTime >= 0) {
            attributes.put("auth_time", Long.valueOf(authTime));
        }
        String sid = sessionSid(request, client);
        if (sid != null) {
            attributes.put("sid", sid);
        }
        List<Object> amr = authMethods(request);
        if (amr != null) {
            attributes.put("amr", amr);
        }
        attributes.put("authorities", authorities(authentication));
        Map<String, Object> principal = principalAttributesOf(authentication);
        if (principal != null) {
            attributes.put(OAuth2TokenContext.PRINCIPAL_ATTRIBUTES, principal);
        }
        if (!resources.isEmpty()) {
            attributes.put(RESOURCE, new ArrayList<Object>(resources));
        }
        TokenSettings tokens = client.getTokenSettings();
        long codeExpires = now + tokens.getAuthorizationCodeTimeToLive() * 1000L;
        OAuth2Authorization authorization = new OAuth2Authorization(OAuth2Parameters.random(16),
                client.getId(), authentication.getName(),
                AuthorizationGrantType.AUTHORIZATION_CODE.getValue(), scopes,
                OAuth2Authorization.ACTIVE, attributes, now, codeExpires);
        if (requestUri != null && !authorizations.consumeToken(OAuth2AuthorizationService.PUSHED_REQUEST,
                OAuth2Parameters.sha256(requestUri), now)) {
            // Another tab finished with it first: one pushed request, one code.
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST, "The request_uri was already used");
        }
        authorizations.save(authorization);
        String code = OAuth2Parameters.random(32);
        authorizations.addToken(authorization.getId(), OAuth2AuthorizationService.CODE,
                OAuth2Parameters.sha256(code), codeExpires);
        Map<String, Object> reply = new LinkedHashMap<String, Object>();
        reply.put("code", code);
        reply.put("state", state);
        reply.put("iss", issuer);
        return redirect(OAuth2Parameters.append(redirectUri, reply));
    }

    private boolean needsConsent(RegisteredClient client, Set<String> scopes,
            Authentication authentication) {
        return client.getClientSettings().isRequireAuthorizationConsent()
                || (consent != null && consent.requiresConsent(client,
                        Collections.unmodifiableSet(scopes), authentication));
    }

    /// The consent question: the application's page, or the built-in one.
    private HttpServer.Response askConsent(HttpServer.Request request, RegisteredClient client,
            Set<String> scopes, String redirectUri, String ticket, Authentication authentication,
            String csrfParameter, String csrfToken) {
        String action = settings.getAuthorizationEndpoint() + "?" + query(request);
        if (consentPage != null) {
            Map<String, Object> sent = new LinkedHashMap<String, Object>();
            sent.put("client_id", client.getClientId());
            sent.put("scope", OAuth2Parameters.scopes(scopes));
            sent.put("ticket", ticket);
            sent.put("action", action);
            return redirect(OAuth2Parameters.append(consentPage, sent));
        }
        String hidden = (csrfParameter == null || csrfToken == null ? ""
                : "<input type=\"hidden\" name=\"" + escape(csrfParameter) + "\" value=\""
                        + escape(csrfToken) + "\">\n")
                + "<input type=\"hidden\" name=\"ticket\" value=\"" + escape(ticket) + "\">\n";
        String loopback = loopbackWithoutPort(redirectUri);
        String destination = loopback != null ? "an application on this computer"
                : host(redirectUri);
        StringBuilder body = new StringBuilder();
        body.append("<h2>Allow access</h2>\n<p>An application calling itself <strong>");
        body.append(escape(client.getClientName()));
        body.append("</strong> is asking to act as <strong>");
        body.append(escape(authentication.getName()));
        body.append("</strong>.</p>\n<p>It will be signed in through <strong>");
        body.append(escape(destination));
        body.append("</strong>. Allow it only if you just started this from that "
                + "application.</p>\n<form method=\"post\" action=\"");
        body.append(escape(action));
        body.append("\">\n");
        body.append(hidden);
        boolean any = false;
        for (String scope : scopes) {
            if ("openid".equals(scope)) {
                continue;
            }
            if (!any) {
                body.append("<fieldset>\n<legend>It may:</legend>\n");
                any = true;
            }
            body.append("<p><label><input type=\"checkbox\" name=\"scope\" value=\"");
            body.append(escape(scope));
            body.append("\" checked> ");
            body.append(escape(scope));
            body.append("</label></p>\n");
        }
        if (any) {
            body.append("</fieldset>\n");
        }
        body.append("<button type=\"submit\" name=\"decision\" value=\"approve\">Allow</button>\n"
                + "</form>\n<form method=\"post\" action=\"");
        body.append(escape(action));
        body.append("\">\n");
        body.append(hidden);
        body.append("<button type=\"submit\" name=\"decision\" value=\"deny\">Deny</button>\n"
                + "</form>\n");
        return page(200, "Allow access", body.toString());
    }

    /// The host of an absolute address, for showing; the address itself when
    /// it names none.
    private static String host(String uri) {
        int start = uri.indexOf("://");
        if (start < 0) {
            return uri;
        }
        start += 3;
        int end = start;
        while (end < uri.length() && "/?#".indexOf(uri.charAt(end)) < 0) {
            end++;
        }
        return uri.substring(start, end);
    }

    // ----------------------------------------------------------- registration

    /// RFC 7591: a client registering itself; see [ClientRegistrationPolicy].
    private HttpServer.Response register(HttpServer.Request request) {
        requireMethod(request, "POST");
        if (!isJson(request.getHeader("Content-Type"))) {
            throw new Refusal(400, ClientRegistrationException.INVALID_CLIENT_METADATA,
                    "The client metadata must be sent as application/json");
        }
        Object parsed;
        try {
            parsed = Json.parse(request.getBody());
        } catch (IOException malformed) {
            parsed = null;
        } catch (RuntimeException malformed) {
            // The parser's own refusal of what it was sent; answered below
            // like any other body that is not an object.
            parsed = null;
        }
        if (!(parsed instanceof Map)) {
            throw new Refusal(400, ClientRegistrationException.INVALID_CLIENT_METADATA,
                    "The client metadata is not a JSON object");
        }
        Map<String, Object> metadata = new LinkedHashMap<String, Object>();
        for (Object entry : ((Map) parsed).entrySet()) {
            if (entry instanceof Map.Entry) {
                Map.Entry e = (Map.Entry) entry;
                metadata.put(String.valueOf(e.getKey()), e.getValue());
            }
        }
        RegisteredClient client;
        try {
            client = registration.validate(request, Collections.unmodifiableMap(metadata),
                    proposedClient(metadata));
        } catch (ClientRegistrationException refused) {
            throw new Refusal(400, refused.getError(), refused.getMessage(), refused);
        }
        requireSelfRegistered(client);
        clients.save(client);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("client_id", client.getClientId());
        out.put("client_id_issued_at", Long.valueOf(clock.currentTimeMillis() / 1000L));
        out.put("client_name", client.getClientName());
        out.put("redirect_uris", new ArrayList<Object>(client.getRedirectUris()));
        List<Object> grants = new ArrayList<Object>();
        for (AuthorizationGrantType grant : client.getAuthorizationGrantTypes()) {
            grants.add(grant.getValue());
        }
        out.put("grant_types", grants);
        out.put("response_types", list("code"));
        out.put("token_endpoint_auth_method", "none");
        out.put("scope", OAuth2Parameters.scopes(client.getScopes()));
        return json(201, out);
    }

    /// The client a request's metadata describes, checked against what a
    /// self-registered client may be.
    private RegisteredClient proposedClient(Map<String, Object> metadata) {
        String metadataError = ClientRegistrationException.INVALID_CLIENT_METADATA;
        Object uris = metadata.get("redirect_uris");
        if (!(uris instanceof List) || ((List) uris).isEmpty()
                || ((List) uris).size() > MAX_REGISTERED_REDIRECTS) {
            throw new Refusal(400, ClientRegistrationException.INVALID_REDIRECT_URI,
                    "redirect_uris must list one to " + MAX_REGISTERED_REDIRECTS + " addresses");
        }
        String id = OAuth2Parameters.random(16);
        RegisteredClient.Builder b = RegisteredClient.withId(id).clientId(id)
                .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .clientSettings(ClientSettings.builder().requireProofKey(true)
                        .requireAuthorizationConsent(true).build());
        for (Object uri : (List) uris) {
            if (!(uri instanceof String) || !selfRegisteredRedirect((String) uri)) {
                throw new Refusal(400, ClientRegistrationException.INVALID_REDIRECT_URI,
                        "Each redirect address must be https, or http on 127.0.0.1 or [::1], "
                        + "with no fragment or user information");
            }
            b.redirectUri((String) uri);
        }
        Object name = metadata.get("client_name");
        if (name == null) {
            b.clientName("Unnamed client");
        } else if (!(name instanceof String) || !printable((String) name, MAX_CLIENT_NAME)
                || ((String) name).trim().length() == 0) {
            throw new Refusal(400, metadataError, "client_name must be text of at most "
                    + MAX_CLIENT_NAME + " characters");
        } else {
            b.clientName(((String) name).trim());
        }
        // private_key_jwt is registered by the application, not here. A
        // stranger's jwks_uri would be an address this server fetches on the
        // stranger's say-so (a request forgery into the server's network), and
        // open registration has no initial access token or software statement
        // to vouch for the keys; a public client with PKCE loses nothing by it.
        Object method = metadata.get("token_endpoint_auth_method");
        if (method != null && !"none".equals(method)) {
            throw new Refusal(400, metadataError, "Only public clients may register: "
                    + "token_endpoint_auth_method must be none");
        }
        Object grants = metadata.get("grant_types");
        if (grants != null) {
            if (!(grants instanceof List) || !((List) grants).contains("authorization_code")) {
                throw new Refusal(400, metadataError, "grant_types must include "
                        + "authorization_code");
            }
            for (Object grant : (List) grants) {
                if ("refresh_token".equals(grant)) {
                    b.authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN);
                } else if (!"authorization_code".equals(grant)) {
                    throw new Refusal(400, metadataError, "grant_types may only be "
                            + "authorization_code and refresh_token");
                }
            }
        }
        Object responses = metadata.get("response_types");
        if (responses != null && !(responses instanceof List && ((List) responses).size() == 1
                && "code".equals(((List) responses).get(0)))) {
            throw new Refusal(400, metadataError, "response_types must be [\"code\"]");
        }
        Set<String> allowed = registration.allowedScopes();
        Object scope = metadata.get("scope");
        if (scope == null) {
            for (String s : allowed) {
                b.scope(s);
            }
        } else {
            if (!(scope instanceof String)) {
                throw new Refusal(400, metadataError, "scope must be a string");
            }
            for (String s : OAuth2Parameters.scopes((String) scope)) {
                if (!allowed.contains(s)) {
                    throw new Refusal(400, metadataError, "The scope " + s + " is not one a "
                            + "registered client may have");
                }
                b.scope(s);
            }
        }
        return b.build();
    }

    /// What a policy's client must still be: a mistake there is the server's,
    /// so it is answered 500 rather than saved.
    private void requireSelfRegistered(RegisteredClient client) {
        boolean redirectsOk = client != null && !client.getRedirectUris().isEmpty()
                && client.getRedirectUris().size() <= MAX_REGISTERED_REDIRECTS;
        if (redirectsOk) {
            for (String uri : client.getRedirectUris()) {
                redirectsOk &= selfRegisteredRedirect(uri);
            }
        }
        Set<AuthorizationGrantType> grants = client == null ? null
                : client.getAuthorizationGrantTypes();
        if (!redirectsOk || !client.isPublic() || client.getClientSecret() != null
                || !client.getClientSettings().isRequireProofKey()
                || !client.getClientSettings().isRequireAuthorizationConsent()
                || !client.getResources().isEmpty() || client.getAudience() != null
                || !registration.allowedScopes().containsAll(client.getScopes())
                || !grants.contains(AuthorizationGrantType.AUTHORIZATION_CODE)
                || grants.size() > (grants.contains(AuthorizationGrantType.REFRESH_TOKEN) ? 2 : 1)
                || clients.findByClientId(client.getClientId()) != null) {
            throw new IllegalStateException("the ClientRegistrationPolicy returned a client a "
                    + "registration may not create, or one whose client_id is taken");
        }
    }

    /// An https address, or an http one on a loopback address (RFC 8252);
    /// either with no fragment and no user information.
    private static boolean selfRegisteredRedirect(String uri) {
        if (!printable(uri, 2000) || uri.indexOf('#') >= 0 || uri.indexOf(' ') >= 0) {
            return false;
        }
        String rest;
        if (uri.startsWith("https://")) {
            rest = uri.substring(8);
        } else if (loopbackWithoutPort(uri) != null) {
            return host(uri).indexOf('@') < 0;
        } else {
            return false;
        }
        String host = host(uri);
        return host.length() > 0 && host.indexOf('@') < 0 && rest.length() >= host.length();
    }

    private static boolean printable(String value, int max) {
        if (value.length() > max) {
            return false;
        }
        for (int iter = 0 ; iter < value.length() ; iter++) {
            char c = value.charAt(iter);
            if (c < 0x20 || c == 0x7f) {
                return false;
            }
        }
        return true;
    }

    /// When this session completed a credential check, in epoch seconds, or
    /// -1 when that is not known: authentication supplied without a session,
    /// or a session that recorded no sign-in time. Unknown is answered as
    /// unknown -- the grant then carries no `auth_time` -- never as "now",
    /// which would make every freshness check (`max_age`, a step-up) pass
    /// for a sign-in of any age.
    private static long authTime(HttpServer.Request request) {
        HttpSession session = request.getSession(false);
        Object known = session == null ? null : session.getAttribute(AUTH_TIME);
        if (known instanceof Number) {
            return ((Number) known).longValue();
        }
        return -1L;
    }

    /// How this session's credential check was made, as RFC 8176 `amr`
    /// values, or null when the session recorded none.
    private static List<Object> authMethods(HttpServer.Request request) {
        HttpSession session = request.getSession(false);
        Object known = session == null ? null : session.getAttribute(AUTH_METHODS);
        if (!(known instanceof String) || ((String) known).length() == 0) {
            return null;
        }
        List<Object> out = new ArrayList<Object>();
        String text = (String) known;
        int at = 0;
        while (at < text.length()) {
            int end = text.indexOf(' ', at);
            if (end < 0) {
                end = text.length();
            }
            if (end > at) {
                out.add(text.substring(at, end));
            }
            at = end + 1;
        }
        return out;
    }

    /// The RFC 8176 `amr` values for a completed sign-in, space separated:
    /// `hwk` for a passkey (and `user` plus `mfa` when the authenticator
    /// verified the user), otherwise `pwd`, with `otp` and `mfa` added when a
    /// second factor was passed. A kind of sign-in it does not know -- a
    /// remember-me cookie, say -- answers null and nothing is recorded.
    ///
    /// @param secondFactor whether the sign-in passed a second factor
    public static String authMethods(Authentication authentication, boolean secondFactor) {
        if (authentication instanceof com.codename1.backend.security.webauthn.WebAuthnAuthentication) {
            return ((com.codename1.backend.security.webauthn.WebAuthnAuthentication) authentication)
                    .isUserVerified() ? "hwk user mfa" : "hwk";
        }
        if (authentication instanceof com.codename1.backend.security.UsernamePasswordAuthenticationToken) {
            return secondFactor ? "pwd otp mfa" : "pwd";
        }
        return null;
    }

    private static List<Object> authorities(Authentication authentication) {
        List<Object> out = new ArrayList<Object>();
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            out.add(authority.getAuthority());
        }
        return out;
    }

    /// Whether the request's `uri` may be used for `client`: never with a
    /// fragment, and otherwise as the [RedirectUriValidator] says.
    private boolean redirectAllowed(RegisteredClient client, String uri) {
        if (uri.indexOf('#') >= 0) {
            return false;
        }
        RedirectUriValidator v = redirectUriValidator;
        return v == null ? registered(client, uri) : v.isAllowed(client, uri);
    }

    /// Whether `uri` is one of the client's redirect addresses: the same text,
    /// or -- RFC 8252 -- the same `http` loopback address on another port.

    /// The application's [PrincipalAttributes] for `authentication`, copied and checked
    /// to be storable; null when there is no mapper or nothing to record.
    private Map<String, Object> principalAttributesOf(Authentication authentication) {
        PrincipalAttributes mapper = principalAttributes;
        if (mapper == null) {
            return null;
        }
        Map<String, Object> given = mapper.attributesOf(authentication);
        if (given == null || given.isEmpty()) {
            return null;
        }
        Map<String, Object> copy = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> e : given.entrySet()) {
            if (e.getKey() == null) {
                throw new IllegalArgumentException("A principal attribute has no name");
            }
            copy.put(e.getKey(), storable(e.getKey(), e.getValue()));
        }
        return copy;
    }

    /// A JSON-storable copy of `value`, or IllegalArgumentException naming `name`.
    private static Object storable(String name, Object value) {
        if (value == null || value instanceof String || value instanceof Number
                || value instanceof Boolean) {
            return value;
        }
        if (value instanceof java.util.Collection) {
            List<Object> out = new ArrayList<Object>();
            for (Object item : (java.util.Collection) value) {
                out.add(storable(name, item));
            }
            return out;
        }
        if (value instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            for (Object o : ((Map) value).entrySet()) {
                Map.Entry e = (Map.Entry) o;
                out.put(String.valueOf(e.getKey()), storable(name, e.getValue()));
            }
            return out;
        }
        throw new IllegalArgumentException("Principal attribute " + name + " holds a "
                + value.getClass().getName() + "; only strings, numbers, booleans, lists and maps are stored");
    }

    static boolean registered(RegisteredClient client, String uri) {
        if (uri.indexOf('#') >= 0) {
            return false;
        }
        for (String known : client.getRedirectUris()) {
            if (known.equals(uri)) {
                return true;
            }
        }
        String portless = loopbackWithoutPort(uri);
        if (portless != null) {
            for (String known : client.getRedirectUris()) {
                if (portless.equals(loopbackWithoutPort(known))) {
                    return true;
                }
            }
        }
        return false;
    }

    /// An `http://127.0.0.1...` or `http://[::1]...` address with its port
    /// taken out; null for any other address.
    private static String loopbackWithoutPort(String uri) {
        String[] hosts = {"http://127.0.0.1", "http://[::1]"};
        for (String host : hosts) {
            if (uri.startsWith(host)) {
                int at = host.length();
                if (at == uri.length()) {
                    return uri;
                }
                char next = uri.charAt(at);
                if (next == '/' || next == '?') {
                    return uri;
                }
                if (next != ':') {
                    return null;
                }
                int end = at + 1;
                while (end < uri.length() && uri.charAt(end) >= '0' && uri.charAt(end) <= '9') {
                    end++;
                }
                if (end < uri.length() && uri.charAt(end) != '/' && uri.charAt(end) != '?') {
                    return null;
                }
                return host + uri.substring(end);
            }
        }
        return null;
    }

    private static boolean isChallenge(String challenge) {
        if (challenge.length() < 43 || challenge.length() > 128) {
            return false;
        }
        for (int iter = 0 ; iter < challenge.length() ; iter++) {
            char c = challenge.charAt(iter);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '.' || c == '_' || c == '~')) {
                return false;
            }
        }
        return true;
    }

    private static HttpServer.Response redirectError(String redirectUri, String state,
            String issuer, String code, String description) {
        Map<String, Object> answer = new LinkedHashMap<String, Object>();
        answer.put("error", code);
        answer.put("error_description", description);
        answer.put("state", state);
        answer.put("iss", issuer);
        return redirect(OAuth2Parameters.append(redirectUri, answer));
    }

    private static HttpServer.Response redirect(String location) {
        Map<String, Object> headers = new LinkedHashMap<String, Object>();
        headers.put("Location", location);
        headers.put("Cache-Control", "no-store");
        headers.put("Referrer-Policy", "no-referrer");
        return new HttpServer.Response(302, "text/plain; charset=utf-8", new byte[0], headers);
    }

    // --------------------------------------------------------- the token endpoint

    private HttpServer.Response token(HttpServer.Request request) {
        requireMethod(request, "POST");
        RegisteredClient client = authenticateClient(request, settings.getTokenEndpoint());
        String grantType = formParam(request, "grant_type");
        if (grantType == null) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST, "grant_type is required");
        }
        // Refused here while there is no issuer, before a code or a refresh token is spent on
        // an answer that could not be given: the client can then send the request again.
        issuer(request);
        long now = clock.currentTimeMillis();
        purge(now);
        // A DPoP proof (RFC 9449) binds what is issued to the key it was
        // signed with; the thumbprint reaches issue() through the request.
        String proof = request.getHeader("DPoP");
        if (proof == null && client.getClientSettings().isRequireDPoP()) {
            throw new Refusal(400, "invalid_dpop_proof", "This client must send a DPoP proof");
        }
        if (proof != null) {
            try {
                // Recorded as used only in issue(), once the grant holds.
                com.codename1.backend.security.oauth2.jwt.DPoPProofVerifier.Proof checked = dpop.check(proof,
                        "POST", issuer(request) + settings.getTokenEndpoint(), null);
                request.setAttribute(DPOP_PROOF, checked);
                request.setAttribute(DPOP_JKT, checked.getThumbprint());
            } catch (JwtException bad) {
                throw new Refusal(400, "invalid_dpop_proof", bad.getMessage(), bad);
            }
        }
        Map<String, Object> answer;
        if ("authorization_code".equals(grantType)) {
            answer = redeemCode(request, client, now);
        } else if ("refresh_token".equals(grantType)) {
            answer = refresh(request, client, now);
        } else if ("client_credentials".equals(grantType)) {
            answer = clientCredentials(request, client, now);
        } else if (AuthorizationGrantType.DEVICE_CODE.getValue().equals(grantType)) {
            answer = redeemDeviceCode(request, client, now);
        } else {
            throw new Refusal(400, OAuth2ErrorCodes.UNSUPPORTED_GRANT_TYPE,
                    "This server does not issue tokens for that grant_type");
        }
        return json(200, answer);
    }

    private static String bindingHash(String refreshTokenHash) {
        return OAuth2Parameters.sha256("dpop:" + refreshTokenHash);
    }

    // ------------------------------------------------------------------- logout

    /// The session attribute naming the user's session to the clients it
    /// signed in to (OpenID Connect `sid`), and the one listing those clients.
    private static final String SESSION_SID = "cn1.oauth2.sid";
    private static final String SESSION_CLIENTS = "cn1.oauth2.sid.clients";
    private static final String SESSION_SUB = "cn1.oauth2.sid.sub";

    /// What the end-session endpoint does to end the session once the request
    /// checks out. The configurer hands over the server's logout handlers; on
    /// its own the server notifies clients and invalidates the session.
    private LogoutHandler endSessionHandler;

    /// Sets how the end-session endpoint signs the user out; see
    /// [#backChannelLogout] for the part that notifies clients.
    public void endSessionHandler(LogoutHandler handler) {
        this.endSessionHandler = handler;
    }

    /// The logout handler that posts a logout token (OpenID Connect
    /// Back-Channel Logout 1.0) to each client the session signed in to that
    /// has a back-channel logout URI. It runs before the session is
    /// invalidated, since that is where it finds the clients.
    public LogoutHandler backChannelLogout() {
        return new LogoutHandler() {
            @Override
            public void logout(HttpServer.Request request, Authentication authentication) {
                notifyClients(request, authentication == null ? null : authentication.getName());
            }
        };
    }

    /// The name of the user signed in to `session`, or null. A hint with no
    /// sid (one issued before sids were recorded) ends a session only when
    /// it names that user: otherwise anyone's ID token would sign anyone out.
    private static String sessionPrincipal(HttpSession session) {
        Object context = session.getAttribute(
                com.codename1.backend.security.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        if (!(context instanceof com.codename1.backend.security.SecurityContext)) {
            return null;
        }
        Authentication signedIn = ((com.codename1.backend.security.SecurityContext) context).getAuthentication();
        return signedIn == null ? null : signedIn.getName();
    }

    /// The sid of the request's session, made on first use, and a note that
    /// `client` signed in under it. Null with no session (a stateless
    /// server has nothing a logout could end).
    private static String sessionSid(HttpServer.Request request, RegisteredClient client) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return null;
        }
        Object sid = session.getAttribute(SESSION_SID);
        if (!(sid instanceof String)) {
            sid = OAuth2Parameters.random(16);
            session.setAttribute(SESSION_SID, sid);
        }
        Object listed = session.getAttribute(SESSION_CLIENTS);
        Set<String> ids = listed instanceof String ? OAuth2Parameters.scopes((String) listed)
                : new LinkedHashSet<String>();
        if (client.getId().indexOf(' ') < 0 && ids.add(client.getId())) {
            session.setAttribute(SESSION_CLIENTS, OAuth2Parameters.scopes(ids));
        }
        return (String) sid;
    }

    private void notifyClients(HttpServer.Request request, String subject) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return;
        }
        Object sid = session.getAttribute(SESSION_SID);
        Object listed = session.getAttribute(SESSION_CLIENTS);
        Object hinted = session.getAttribute(SESSION_SUB);
        session.removeAttribute(SESSION_SUB);
        if (subject == null && hinted instanceof String) {
            subject = (String) hinted;
        }
        session.removeAttribute(SESSION_CLIENTS);
        if (!(sid instanceof String) || !(listed instanceof String)) {
            return;
        }
        String issuer;
        try {
            issuer = issuer(request);
        } catch (Refusal noHost) {
            return;
        }
        for (String id : OAuth2Parameters.scopes((String) listed)) {
            RegisteredClient client = clients.findById(id);
            BackChannelLogoutSender sender = client == null ? null : client.getClientSettings().logoutSender();
            if (sender != null) {
                sender.send(client.getClientSettings().getBackChannelLogoutUri(),
                        logoutToken(issuer, client.getClientId(), subject, (String) sid));
            }
        }
    }

    /// A logout token: who signed out and of which session, for one client.
    String logoutToken(String issuer, String clientId, String subject, String sid) {
        Jwk signing = signer();
        long now = clock.currentTimeMillis() / 1000L;
        Map<String, Object> events = new LinkedHashMap<String, Object>();
        events.put("http://schemas.openid.net/event/backchannel-logout", new LinkedHashMap<String, Object>());
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder().issuer(issuer).audience(clientId)
                .issuedAt(now).expiresAt(now + 120).id(OAuth2Parameters.random(12))
                .claim("events", events).claim("sid", sid);
        if (subject != null) {
            claims.subject(subject);
        }
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.from(
                AuthorizationServerKeys.algorithm(signing))).keyId(signing.getKeyId())
                .type("logout+jwt").build(), claims.build())).getTokenValue();
    }

    private Jwk signer() {
        for (Jwk key : signingKeys()) {
            if (key.isPrivate() && AuthorizationServerKeys.algorithm(key) != null) {
                return key;
            }
        }
        throw new IllegalStateException("There is no private key to sign with");
    }

    /// OpenID Connect RP-Initiated Logout 1.0. An `id_token_hint` this server
    /// issued is required, as Spring Authorization Server requires it: it is
    /// what makes a cross-site request to sign out more than a forgery. An
    /// expired one is accepted, since a user signs out long after signing in.
    private HttpServer.Response endSession(HttpServer.Request request) {
        boolean post = "POST".equals(request.getMethod());
        if (!post && !"GET".equals(request.getMethod())) {
            throw new Refusal(405, OAuth2ErrorCodes.INVALID_REQUEST, "GET or POST");
        }
        String hint = endSessionParam(request, post, "id_token_hint");
        if (hint == null) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST, "id_token_hint is required");
        }
        Jwt id;
        try {
            id = hintDecoder.decode(hint);
        } catch (JwtException notOurs) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST,
                    "The id_token_hint is not one this server issued", notOurs);
        }
        List<String> audience = id.getAudience();
        if (!issuer(request).equals(id.getIssuer()) || audience.isEmpty()) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST,
                    "The id_token_hint is not one this server issued");
        }
        String clientId = endSessionParam(request, post, "client_id");
        if (clientId != null && !audience.contains(clientId)) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST,
                    "The id_token_hint was not issued to that client");
        }
        if (clientId == null) {
            String azp = id.getClaimAsString("azp");
            clientId = azp != null ? azp : audience.get(0);
        }
        RegisteredClient client = clients.findByClientId(clientId);
        if (client == null) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST, "Unknown client");
        }
        String target = endSessionParam(request, post, "post_logout_redirect_uri");
        if (target != null && !client.getClientSettings().getPostLogoutRedirectUris().contains(target)) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST,
                    "post_logout_redirect_uri is not registered for this client");
        }
        // The session is ended only when it is the one the hint was issued in:
        // a token from another session signs nobody else out.
        HttpSession session = request.getSession(false);
        String hintSid = id.getClaimAsString("sid");
        if (session != null && (hintSid == null ? id.getSubject() != null
                && id.getSubject().equals(sessionPrincipal(session))
                : hintSid.equals(session.getAttribute(SESSION_SID)))) {
            if (endSessionHandler != null) {
                // The handlers are given no authentication here; the hint
                // says who is signing out.
                session.setAttribute(SESSION_SUB, id.getSubject());
                endSessionHandler.logout(request, null);
            } else {
                notifyClients(request, id.getSubject());
                session.invalidate();
            }
        }
        if (target != null) {
            String state = endSessionParam(request, post, "state");
            return redirect(state == null ? target : target + (target.indexOf('?') < 0 ? '?' : '&')
                    + "state=" + OAuth2Parameters.encode(state));
        }
        Map<String, Object> headers = new LinkedHashMap<String, Object>();
        headers.put("Cache-Control", "no-store");
        return new HttpServer.Response(200, "text/html; charset=utf-8", OAuth2Parameters.utf8(
                "<!doctype html><html><head><meta charset=\"utf-8\"><title>Signed out</title></head>"
                + "<body><p>You are signed out.</p></body></html>"), headers);
    }

    private static String endSessionParam(HttpServer.Request request, boolean post, String name) {
        String value;
        try {
            value = post ? formParam(request, name) : request.queryParam(name);
        } catch (RuntimeException malformed) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST, "The request is malformed", malformed);
        }
        return value == null || value.length() == 0 ? null : value;
    }

    private static void requireGrant(RegisteredClient client, AuthorizationGrantType grant) {
        if (!client.getAuthorizationGrantTypes().contains(grant)) {
            throw new Refusal(400, OAuth2ErrorCodes.UNAUTHORIZED_CLIENT,
                    "The client may not use this grant");
        }
    }

    /// Whether a secret that was used up is being presented long enough after
    /// its use to be a replay, rather than the same request arriving twice.
    ///
    /// A client that retries, or refreshes from two threads at once, presents
    /// one secret twice within moments, and so do two processes handed the
    /// same request: one is answered, the other refused, and that is all.
    /// Ending the grant for it would also race the request that won, whose
    /// answer is still being written. Ten seconds on, a second presentation
    /// is somebody else's.
    private static boolean replayed(OAuth2AuthorizationService.StoredToken stored, long now) {
        return now - stored.getPolledAt() >= REUSE_GRACE_MILLIS;
    }

    private static Refusal invalidGrant() {
        // One answer for every way a grant can be wrong: which way it was is
        // not something whoever holds a bad one should learn.
        return new Refusal(400, OAuth2ErrorCodes.INVALID_GRANT,
                "The grant is invalid, expired, revoked or was issued to another client");
    }

    private Map<String, Object> redeemCode(HttpServer.Request request, RegisteredClient client,
                                           long now) {
        requireGrant(client, AuthorizationGrantType.AUTHORIZATION_CODE);
        String code = formParam(request, "code");
        if (code == null || code.length() == 0) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST, "code is required");
        }
        String hash = OAuth2Parameters.sha256(code);
        OAuth2AuthorizationService.StoredToken stored = authorizations.findToken(
                OAuth2AuthorizationService.CODE, hash);
        if (stored == null) {
            throw invalidGrant();
        }
        if (stored.isUsed()) {
            // A code presented again was seen by two parties, and one of them
            // is not the client: everything issued from it goes.
            if (replayed(stored, now)) {
                authorizations.remove(stored.getAuthorizationId());
            }
            throw invalidGrant();
        }
        OAuth2Authorization authorization = stored.getExpiresAt() <= now ? null
                : authorizations.findById(stored.getAuthorizationId());
        if (authorization == null) {
            throw invalidGrant();
        }
        String sentRedirect = formParam(request, "redirect_uri");
        Object challenge = authorization.getAttribute("code_challenge");
        String verifier = formParam(request, "code_verifier");
        boolean good = authorization.getRegisteredClientId().equals(client.getId());
        // The address must be repeated exactly when the request named one.
        if (Boolean.TRUE.equals(authorization.getAttribute("redirect_uri_sent"))
                || sentRedirect != null) {
            good &= sentRedirect != null
                    && sentRedirect.equals(authorization.getAttribute("redirect_uri"));
        }
        if (challenge instanceof String) {
            good &= verifier != null && verifier.length() >= 43 && verifier.length() <= 128
                    && OAuth2Parameters.equalsConstantTime((String) challenge,
                            OAuth2Parameters.sha256(verifier));
        } else {
            // A verifier for a request that had no challenge: the challenge
            // was stripped on the way, which is the attack PKCE exists for.
            good &= verifier == null;
        }
        if (!good) {
            // A wrong guess spends the code, and the grant it stood for goes
            // with it: there is no second try at a verifier.
            authorizations.consumeToken(OAuth2AuthorizationService.CODE, hash, now);
            authorizations.remove(authorization.getId());
            throw invalidGrant();
        }
        // Everything above was reading. This one statement is what decides
        // between two requests that present the same code at the same moment,
        // in this process or in two: exactly one of them changes the row. The
        // other is refused and takes nothing away from the one that won --
        // revoking here would race the winner's own writes, and a code
        // presented after this moment is caught above, by its mark.
        spendProof(request);
        if (!authorizations.consumeToken(OAuth2AuthorizationService.CODE, hash, now)) {
            throw invalidGrant();
        }
        return issue(request, client, authorization, authorization.getPrincipalName(),
                "authorization_code", authorization.getScopes(), now, null);
    }

    private Map<String, Object> refresh(HttpServer.Request request, RegisteredClient client,
                                        long now) {
        requireGrant(client, AuthorizationGrantType.REFRESH_TOKEN);
        String presented = formParam(request, "refresh_token");
        if (presented == null || presented.length() == 0) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST, "refresh_token is required");
        }
        String hash = OAuth2Parameters.sha256(presented);
        boolean reuse = client.getTokenSettings().isReuseRefreshTokens();
        OAuth2AuthorizationService.StoredToken stored = authorizations.findToken(
                OAuth2AuthorizationService.REFRESH_TOKEN, hash);
        if (stored == null) {
            throw invalidGrant();
        }
        OAuth2Authorization authorization = authorizations.findById(stored.getAuthorizationId());
        if (authorization == null || !authorization.getRegisteredClientId().equals(client.getId())
                || !OAuth2Authorization.ACTIVE.equals(authorization.getStatus())) {
            throw invalidGrant();
        }
        if (stored.isUsed()) {
            // A token that was already replaced: whoever presents it is not
            // the holder of the one that replaced it. Which of the two is the
            // thief cannot be told, so neither keeps anything.
            if (replayed(stored, now)) {
                authorizations.remove(authorization.getId());
            }
            throw invalidGrant();
        }
        if (stored.getExpiresAt() <= now) {
            throw invalidGrant();
        }
        // A refresh token issued with a proof is refreshed only with a proof
        // by the same key (RFC 9449 section 5): otherwise a stolen one would
        // buy plain bearer tokens.
        String[] binding = binding(hash, now);
        if (binding != null && !binding[0].equals(request.getAttribute(DPOP_JKT))) {
            throw new Refusal(400, "invalid_dpop_proof",
                    "This refresh token is bound to a key: send a DPoP proof signed by it");
        }
        Set<String> scopes = authorization.getScopes();
        String asked = formParam(request, "scope");
        if (asked != null) {
            Set<String> narrowed = OAuth2Parameters.scopes(asked);
            if (!scopes.containsAll(narrowed)) {
                throw new Refusal(400, OAuth2ErrorCodes.INVALID_SCOPE,
                        "A scope asked for is not one the grant has");
            }
            scopes = narrowed;
        }
        spendProof(request);
        if (!reuse && !authorizations.consumeToken(OAuth2AuthorizationService.REFRESH_TOKEN,
                hash, now)) {
            // Another request used it between the read and here: of two that
            // refresh at the same moment one is answered, and the other is
            // refused without ending the grant under the one that won. The
            // token presented again after this is caught above, by its mark.
            throw invalidGrant();
        }
        return issue(request, client, authorization, authorization.getPrincipalName(),
                "refresh_token", scopes, now, reuse ? presented : null);
    }

    private Map<String, Object> clientCredentials(HttpServer.Request request,
                                                  RegisteredClient client, long now) {
        requireGrant(client, AuthorizationGrantType.CLIENT_CREDENTIALS);
        if (client.isPublic()) {
            throw invalidClient(false);
        }
        Set<String> scopes = OAuth2Parameters.scopes(formParam(request, "scope"));
        if (!client.getScopes().containsAll(scopes)) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_SCOPE,
                    "A scope asked for is not one the client was registered with");
        }
        scopes.remove("openid");
        List<String> resources = resources(client, OAuth2Parameters.values(form(request), RESOURCE));
        Map<String, Object> attributes = new LinkedHashMap<String, Object>();
        attributes.put(RESOURCE, new ArrayList<String>(resources));
        OAuth2Authorization authorization = new OAuth2Authorization(OAuth2Parameters.random(16),
                client.getId(), client.getClientId(), AuthorizationGrantType.CLIENT_CREDENTIALS.getValue(),
                scopes, OAuth2Authorization.ACTIVE, attributes, now,
                now + client.getTokenSettings().getAccessTokenTimeToLive() * 1000L);
        authorizations.save(authorization);
        return issue(request, client, authorization, client.getClientId(), "client_credentials", scopes,
                now, null, resources);
    }

    /// Signs what a grant yields and answers with it.
    ///
    /// @param authorization the stored grant
    /// @param keptRefreshToken the refresh token to hand back unchanged, or
    /// null to issue a new one where the client may have one
    private Map<String, Object> issue(HttpServer.Request request, RegisteredClient client,
            OAuth2Authorization authorization, String principal, String grantType,
            Set<String> scopes, long now, String keptRefreshToken) {
        return issue(request, client, authorization, principal, grantType, scopes, now,
                keptRefreshToken, granted(request, client, authorization));
    }

    /// The resource servers a token issued under `authorization` is for: what
    /// this request to the token endpoint names, which must be among those
    /// the grant was made for when it was made for any (RFC 8707 section
    /// 2.2); otherwise the grant's own. Empty for the default audience.
    private List<String> granted(HttpServer.Request request, RegisteredClient client,
                                 OAuth2Authorization authorization) {
        List<String> of = new ArrayList<String>();
        Object kept = authorization.getAttribute(RESOURCE);
        if (kept instanceof List) {
            for (Object one : (List) kept) {
                if (one instanceof String) {
                    of.add((String) one);
                }
            }
        }
        List<String> asked = resources(client, OAuth2Parameters.values(form(request), RESOURCE));
        if (asked.isEmpty()) {
            return of;
        }
        if (!of.isEmpty() && !of.containsAll(asked)) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_TARGET,
                    "A resource asked for is not one the grant was made for");
        }
        return asked;
    }

    /// `asked`, checked: each an absolute address with no fragment, and one
    /// the client was registered with when it was registered with any.
    private static List<String> resources(RegisteredClient client, List<String> asked) {
        List<String> out = new ArrayList<String>();
        for (String resource : asked) {
            if (!RegisteredClient.isResource(resource)) {
                throw new Refusal(400, OAuth2ErrorCodes.INVALID_TARGET,
                        "A resource is an absolute address with no fragment");
            }
            if (!client.getResources().isEmpty() && !client.getResources().contains(resource)) {
                throw new Refusal(400, OAuth2ErrorCodes.INVALID_TARGET,
                        "A resource asked for is not one the client was registered with");
            }
            if (!out.contains(resource)) {
                out.add(resource);
            }
        }
        return out;
    }

    /// The request's query, without the `?`; empty when it has none.
    private static String query(HttpServer.Request request) {
        String target = request.getTarget();
        int mark = target == null ? -1 : target.indexOf('?');
        return mark < 0 ? "" : target.substring(mark + 1);
    }

    /// The request's form body; empty when it sent another kind.
    private static String form(HttpServer.Request request) {
        String type = request.getHeader("Content-Type");
        if (!isForm(type)) {
            return "";
        }
        String body = request.getBody();
        return body == null ? "" : body;
    }

    private static boolean isForm(String contentType) {
        if (contentType == null) {
            return false;
        }
        int semicolon = contentType.indexOf(';');
        String mediaType = semicolon < 0 ? contentType : contentType.substring(0, semicolon);
        return "application/x-www-form-urlencoded".equalsIgnoreCase(mediaType.trim());
    }

    /// Token, revocation and device authorization parameters belong in the
    /// form body. Query fields reserved by OAuth are refused even when a body
    /// value or Basic authentication would otherwise take precedence.
    private static void requireEndpointForm(HttpServer.Request request) {
        if (!isForm(request.getHeader("Content-Type"))) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST,
                    "This endpoint requires an application/x-www-form-urlencoded body");
        }
        String query = query(request);
        int start = 0;
        while (start < query.length()) {
            int amp = query.indexOf('&', start);
            int end = amp < 0 ? query.length() : amp;
            int equals = query.indexOf('=', start);
            String name = OAuth2Parameters.decode(query.substring(start,
                    equals < 0 || equals > end ? end : equals));
            for (String reserved : FORM_PARAMETERS) {
                if (reserved.equals(name)) {
                    throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST,
                            "OAuth parameters must be sent in the form body");
                }
            }
            start = end + 1;
        }
    }

    private static String formParam(HttpServer.Request request, String name) {
        return OAuth2Parameters.parse(form(request)).get(name);
    }

    /// @param resources the resource servers the access token is for; empty
    /// for the default audience
    private Map<String, Object> issue(HttpServer.Request request, RegisteredClient client,
            OAuth2Authorization authorization, String principal, String grantType,
            Set<String> scopes, long now, String keptRefreshToken, List<String> resources) {
        String issuer = issuer(request);
        TokenSettings settings = client.getTokenSettings();
        long nowSeconds = now / 1000L;
        Jwk signing = null;
        for (Jwk key : signingKeys()) {
            if (key.isPrivate() && AuthorizationServerKeys.algorithm(key) != null) {
                signing = key;
                break;
            }
        }
        if (signing == null) {
            throw new IllegalStateException("There is no private key to sign with");
        }
        SignatureAlgorithm algorithm = SignatureAlgorithm.from(
                AuthorizationServerKeys.algorithm(signing));
        // The id of the grant leads the token's own, which is how the user
        // info and revocation endpoints find the grant a token was issued under.
        String jti = (authorization == null ? "" : authorization.getId() + ".")
                + OAuth2Parameters.random(12);
        // Who the token is for is the resource server (RFC 9068 section 3):
        // what the request named, or this server's default. Who it was issued
        // to is the client_id claim. An ID token, below, is the other way
        // round -- it is for the client.
        List<String> audience = new ArrayList<String>(resources);
        if (audience.isEmpty()) {
            audience.add(client.getAudience() != null ? client.getAudience()
                    : defaultAudience != null ? defaultAudience : issuer);
        }
        JwtClaimsSet.Builder access = JwtClaimsSet.builder().issuer(issuer).subject(principal)
                .audience(audience).issuedAt(nowSeconds).notBefore(nowSeconds)
                .expiresAt(nowSeconds + settings.getAccessTokenTimeToLive()).id(jti)
                .claim("client_id", client.getClientId());
        if (!scopes.isEmpty()) {
            access.claim("scope", OAuth2Parameters.scopes(scopes));
        }
        Object jkt = request.getAttribute(DPOP_JKT);
        spendProof(request);
        Map<String, Object> cnf = new LinkedHashMap<String, Object>();
        if (jkt != null) {
            cnf.put("jkt", jkt);
        }
        if (settings.isX509CertificateBoundAccessTokens()) {
            byte[] certificate = request.getPeerCertificate();
            if (certificate == null) {
                throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST,
                        "This client's tokens are bound to its TLS client certificate, and there is none");
            }
            cnf.put("x5t#S256", Base64Url.encode(Crypto.sha256(certificate)));
        }
        if (!cnf.isEmpty()) {
            access.claim("cnf", cnf);
        }
        if (customizer != null) {
            customizer.customize(new OAuth2TokenContext(OAuth2TokenContext.ACCESS_TOKEN, client,
                    authorization, principal, grantType, scopes, access));
        }
        JwtClaimsSet accessClaims = access.build();
        // An opaque token is a random reference to claims kept here (RFC
        // 7662): it has no dot, which is how it is told from a JWT when it
        // comes back.
        boolean reference = settings.isReferenceAccessTokens();
        String accessToken = reference ? OAuth2Parameters.random(32) : encoder.encode(
                JwtEncoderParameters.from(JwsHeader.with(algorithm).keyId(signing.getKeyId())
                        .type("at+jwt").build(), accessClaims)).getTokenValue();
        long accessExpiresAt = now + settings.getAccessTokenTimeToLive() * 1000L;
        Map<String, Object> answer = new LinkedHashMap<String, Object>();
        answer.put("access_token", accessToken);
        answer.put("token_type", jkt != null ? "DPoP" : "Bearer");
        answer.put("expires_in", Long.valueOf(settings.getAccessTokenTimeToLive()));
        if (!scopes.isEmpty()) {
            answer.put("scope", OAuth2Parameters.scopes(scopes));
        }
        if (authorization == null) {
            if (reference) {
                authorizations.addTokenData(OAuth2AuthorizationService.ACCESS_TOKEN, "", OAuth2Parameters.sha256(accessToken),
                        accessExpiresAt, Json.write(accessClaims.getClaims()));
            }
            return answer;
        }
        String refreshToken = null;
        long expiresAt = now + settings.getAccessTokenTimeToLive() * 1000L;
        if (!AuthorizationGrantType.CLIENT_CREDENTIALS.getValue().equals(grantType)
                && client.getAuthorizationGrantTypes().contains(AuthorizationGrantType.REFRESH_TOKEN)) {
            expiresAt = now + settings.getRefreshTokenTimeToLive() * 1000L;
            refreshToken = keptRefreshToken == null ? OAuth2Parameters.random(32) : keptRefreshToken;
        }
        if (!authorizations.issueTokens(authorization.getId(), now, expiresAt,
                refreshToken == null ? null : OAuth2Parameters.sha256(refreshToken),
                keptRefreshToken != null)) {
            throw invalidGrant();
        }
        if (reference) {
            // After the grant was extended, not before: a token stored for a
            // grant revoked in between is caught at introspection, which asks
            // whether the grant still stands.
            authorizations.addTokenData(OAuth2AuthorizationService.ACCESS_TOKEN, authorization.getId(), OAuth2Parameters.sha256(accessToken),
                    accessExpiresAt, Json.write(accessClaims.getClaims()));
        }
        if (refreshToken != null) {
            boolean handOut = true;
            if (jkt != null && keptRefreshToken == null) {
                try {
                    // Never expires on its own (see DPOP_BINDING); a rotated
                    // token's row goes when the grant does, so rows grow with
                    // rotations of one grant, never past its lifetime.
                    authorizations.addTokenData(DPOP_BINDING, authorization.getId(),
                            bindingHash(OAuth2Parameters.sha256(refreshToken)), FOREVER, (String) jkt);
                } catch (UnsupportedOperationException noBinding) {
                    // A store that cannot keep the binding gets no refresh
                    // token: an unbound one would buy bearer tokens.
                    handOut = false;
                }
            }
            if (handOut) {
                answer.put("refresh_token", refreshToken);
            }
        }
        if (scopes.contains("openid")) {
            JwtClaimsSet.Builder id = JwtClaimsSet.builder();
            for (Map.Entry<String, Object> claim : userClaims(principal, scopes).entrySet()) {
                id.claim(claim.getKey(), claim.getValue());
            }
            id.issuer(issuer).subject(principal).audience(client.getClientId())
                    .issuedAt(nowSeconds).expiresAt(nowSeconds + settings.getIdTokenTimeToLive())
                    .claim("azp", client.getClientId())
                    .claim("at_hash", leftHalf(accessToken));
            Object authTime = authorization.getAttribute("auth_time");
            if (authTime instanceof Number) {
                id.claim("auth_time", Long.valueOf(((Number) authTime).longValue()));
            }
            Object amr = authorization.getAttribute("amr");
            if (amr instanceof List && !((List) amr).isEmpty()) {
                id.claim("amr", new ArrayList<Object>((List) amr));
            }
            Object nonce = authorization.getAttribute("nonce");
            if (nonce instanceof String) {
                id.claim("nonce", nonce);
            }
            Object sid = authorization.getAttribute("sid");
            if (sid instanceof String) {
                id.claim("sid", sid);
            }
            if (customizer != null) {
                customizer.customize(new OAuth2TokenContext(OAuth2TokenContext.ID_TOKEN, client,
                        authorization, principal, grantType, scopes, id));
            }
            answer.put("id_token", encoder.encode(JwtEncoderParameters.from(
                    JwsHeader.with(algorithm).keyId(signing.getKeyId()).type("JWT").build(),
                    id.build())).getTokenValue());
        }
        return answer;
    }

    /// The left half of the SHA-256 of a token, as OpenID Connect's `at_hash`
    /// has it. Both algorithms this server signs with hash with SHA-256.
    static String leftHalf(String token) {
        byte[] digest = Crypto.sha256(OAuth2Parameters.utf8(token));
        byte[] half = new byte[digest.length / 2];
        System.arraycopy(digest, 0, half, 0, half.length);
        return Base64Url.encode(half);
    }

    private Map<String, Object> userClaims(String principal, Set<String> scopes) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (userInfo != null) {
            Map<String, Object> mapped = userInfo.getClaims(principal, scopes);
            if (mapped != null) {
                out.putAll(mapped);
            }
        } else if (scopes.contains("profile")) {
            out.put("preferred_username", principal);
        }
        out.put("sub", principal);
        return out;
    }

    private synchronized void purge(long now) {
        if (now - purgedAt < PURGE_INTERVAL_MILLIS) {
            return;
        }
        purgedAt = now;
        try {
            // Ten minutes after they expired, not at once: a device that polls
            // just too late is owed "expired_token", and a code presented twice
            // "this was used", and neither can be said of a row that is gone.
            authorizations.purgeExpired(now - PURGE_GRACE_MILLIS, 200);
        } catch (RuntimeException failed) {
            System.err.println("cn1: expired authorizations could not be purged: "
                    + failed.getMessage());
        }
    }

    // ---------------------------------------------------------- revocation

    private HttpServer.Response revoke(HttpServer.Request request) {
        requireMethod(request, "POST");
        RegisteredClient client = authenticateClient(request, settings.getTokenRevocationEndpoint());
        String token = formParam(request, "token");
        if (token == null || token.length() == 0) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST, "token is required");
        }
        String authorizationId = null;
        OAuth2AuthorizationService.StoredToken stored = authorizations.findToken(
                OAuth2AuthorizationService.REFRESH_TOKEN, OAuth2Parameters.sha256(token));
        if (stored != null) {
            authorizationId = stored.getAuthorizationId();
        } else {
            Jwt access = readAccessToken(token, clock.currentTimeMillis());
            authorizationId = access == null ? null : grantOf(access);
            if (access != null && authorizationId == null && token.indexOf('.') < 0
                    && client.getClientId().equals(access.getClaimAsString("client_id"))) {
                // An opaque client_credentials token has no grant to end: it
                // is used up by itself.
                authorizations.consumeToken(OAuth2AuthorizationService.ACCESS_TOKEN,
                        OAuth2Parameters.sha256(token), clock.currentTimeMillis());
            }
        }
        OAuth2Authorization authorization = authorizationId == null ? null
                : authorizations.findById(authorizationId);
        // Only the client a token was issued to may revoke it; and whatever
        // the token was, the answer is the same (RFC 7009).
        if (authorization != null && authorization.getRegisteredClientId().equals(client.getId())) {
            authorizations.remove(authorization.getId());
        }
        return json(200, new LinkedHashMap<String, Object>());
    }

    /// The id of the grant an access token was issued under, or null.
    private static String grantOf(Jwt token) {
        String jti = token.getId();
        int dot = jti == null ? -1 : jti.indexOf('.');
        return dot <= 0 ? null : jti.substring(0, dot);
    }

    /// An access token this server issued, read back: a JWT whose signature
    /// verifies and that has not expired, or an opaque token that is stored,
    /// not used up and unexpired. Null for anything else. Whether its grant
    /// still stands is the caller's to ask.
    private Jwt readAccessToken(String token, long now) {
        if (token == null || token.length() == 0) {
            return null;
        }
        if (token.indexOf('.') < 0) {
            String[] stored;
            try {
                stored = authorizations.findTokenData(OAuth2AuthorizationService.ACCESS_TOKEN,
                        OAuth2Parameters.sha256(token), now);
            } catch (UnsupportedOperationException noOpaqueTokens) {
                return null;
            }
            if (stored == null) {
                return null;
            }
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> claims = Json.parseObject(stored[0]);
                return new Jwt(token, Collections.<String, Object>singletonMap("typ", "opaque"), claims);
            } catch (IOException damaged) {
                return null;
            }
        }
        Jwt jwt;
        try {
            jwt = decoder.decode(token);
        } catch (JwtException notOurs) {
            return null;
        }
        Long exp = jwt.getExpiresAt();
        return exp == null || exp.longValue() * 1000L <= now ? null : jwt;
    }

    /// Whether the grant with this id exists and is active.
    private boolean liveGrant(String id, long now) {
        OAuth2Authorization grant = authorizations.findById(id);
        return grant != null && OAuth2Authorization.ACTIVE.equals(grant.getStatus())
                && grant.getExpiresAt() > now;
    }

    // -------------------------------------------------------- introspection

    /// RFC 7662: what a token is, for the client it was issued to, or for a
    /// resource server registered with
    /// [ClientSettings#isIntrospectAnyToken]. Every other caller, and every
    /// token that is not active -- revoked, expired, used, another issuer's,
    /// never issued -- gets `{"active": false}` and nothing else.
    /// Client authentication fields: never part of the pushed request.
    private static final String[] CREDENTIAL_PARAMETERS = {"client_secret", "client_assertion",
        "client_assertion_type"};

    /// The RFC 9126 endpoint: a client posts what it would have put in the
    /// authorization URL, authenticated as it would be at the token endpoint,
    /// and gets a `request_uri` to send the browser with instead. The checks
    /// here only fail early; the authorization endpoint checks the stored
    /// parameters again exactly as if they had come in its query.
    private HttpServer.Response pushAuthorizationRequest(HttpServer.Request request) {
        requireMethod(request, "POST");
        requireEndpointForm(request);
        RegisteredClient client = authenticateClient(request,
                settings.getPushedAuthorizationRequestEndpoint());
        String form = form(request);
        Map<String, String> sent = OAuth2Parameters.parse(form);
        if (sent.containsKey("request_uri") || sent.containsKey("request")) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST,
                    "A pushed request cannot itself name a request_uri or a request object");
        }
        if (!client.getAuthorizationGrantTypes().contains(AuthorizationGrantType.AUTHORIZATION_CODE)) {
            throw new Refusal(400, OAuth2ErrorCodes.UNAUTHORIZED_CLIENT,
                    "The client may not use the authorization code grant");
        }
        String redirectUri = sent.get("redirect_uri");
        if (redirectUri == null ? client.getRedirectUris().size() != 1
                : !redirectAllowed(client, redirectUri)) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST,
                    "The redirect_uri is not one the client registered");
        }
        if (!"code".equals(sent.get("response_type"))) {
            throw new Refusal(400, OAuth2ErrorCodes.UNSUPPORTED_RESPONSE_TYPE, "response_type must be code");
        }
        if (!client.getScopes().containsAll(OAuth2Parameters.scopes(sent.get("scope")))) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_SCOPE,
                    "A scope asked for is not one the client was registered with");
        }
        String challenge = sent.get("code_challenge");
        if (challenge == null ? client.isPublic() || client.getClientSettings().isRequireProofKey()
                : !"S256".equals(sent.get("code_challenge_method")) || !isChallenge(challenge)) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST,
                    "A code_challenge with code_challenge_method S256 is required");
        }
        StringBuilder kept = new StringBuilder("client_id=").append(OAuth2Parameters.encode(client.getClientId()));
        int start = 0;
        while (start < form.length()) {
            int amp = form.indexOf('&', start);
            int end = amp < 0 ? form.length() : amp;
            int equals = form.indexOf('=', start);
            String name = OAuth2Parameters.decode(form.substring(start, equals < 0 || equals > end ? end : equals));
            boolean drop = "client_id".equals(name);
            for (String credential : CREDENTIAL_PARAMETERS) {
                drop |= credential.equals(name);
            }
            if (!drop && end > start) {
                kept.append('&').append(form, start, end);
            }
            start = end + 1;
        }
        long now = clock.currentTimeMillis();
        String requestUri = "urn:ietf:params:oauth:request_uri:" + OAuth2Parameters.random(32);
        authorizations.addTokenData(OAuth2AuthorizationService.PUSHED_REQUEST, "",
                OAuth2Parameters.sha256(requestUri), now + PUSHED_REQUEST_SECONDS * 1000L, kept.toString());
        Map<String, Object> answer = new LinkedHashMap<String, Object>();
        answer.put("request_uri", requestUri);
        answer.put("expires_in", Long.valueOf(PUSHED_REQUEST_SECONDS));
        return json(201, answer);
    }

    /// How long a `request_uri` may be used: RFC 9126 suggests 5 to 600
    /// seconds; long enough for a sign-in page, short enough to be useless
    /// to anyone who reads it from a log.
    private static final long PUSHED_REQUEST_SECONDS = 90;

    private HttpServer.Response introspect(HttpServer.Request request) {
        requireMethod(request, "POST");
        RegisteredClient caller = authenticateClient(request, settings.getTokenIntrospectionEndpoint());
        if (caller.isPublic()) {
            // A public client proves nothing about who it is, so it may not
            // learn anything about any token (RFC 7662 section 4).
            throw invalidClient(false);
        }
        String token = formParam(request, "token");
        if (token == null || token.length() == 0) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST, "token is required");
        }
        long now = clock.currentTimeMillis();
        Map<String, Object> answer = introspection(request, token, now);
        if (answer == null || !(caller.getClientId().equals(answer.get("client_id"))
                || caller.getClientSettings().isIntrospectAnyToken())) {
            answer = new LinkedHashMap<String, Object>();
            answer.put("active", Boolean.FALSE);
        }
        return json(200, answer);
    }

    /// Records the request's DPoP proof as used, once: after the grant was
    /// checked (a junk request records nothing) and before the code or
    /// refresh token is spent (a reused proof leaves the grant as it was).
    private void spendProof(HttpServer.Request request) {
        Object proof = request.getAttribute(DPOP_PROOF);
        if (proof instanceof com.codename1.backend.security.oauth2.jwt.DPoPProofVerifier.Proof) {
            request.setAttribute(DPOP_PROOF, null);
            if (!dpop.firstUse((com.codename1.backend.security.oauth2.jwt.DPoPProofVerifier.Proof) proof)) {
                throw new Refusal(400, "invalid_dpop_proof", "The DPoP proof was used before");
            }
        }
    }

    /// The key a refresh token is bound to, `{jkt}`, or null for none or a
    /// store that keeps no bindings (it never bound one either).
    private String[] binding(String refreshHash, long now) {
        try {
            return authorizations.findTokenData(DPOP_BINDING, bindingHash(refreshHash), now);
        } catch (UnsupportedOperationException noBinding) {
            return null;
        }
    }

    private Map<String, Object> introspection(HttpServer.Request request, String token, long now) {
        if (!"refresh_token".equals(formParam(request, "token_type_hint")) || token.indexOf('.') >= 0) {
            Jwt access = readAccessToken(token, now);
            if (access != null) {
                String grant = grantOf(access);
                if ((grant != null && !liveGrant(grant, now))
                        || !issuer(request).equals(access.getIssuer())) {
                    return null;
                }
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("active", Boolean.TRUE);
                // cnf, below, is what a resource server checks the proof against.
                Object cnf = access.getClaims().get("cnf");
                out.put("token_type", cnf instanceof Map && ((Map) cnf).containsKey("jkt") ? "DPoP" : "Bearer");
                for (Map.Entry<String, Object> claim : access.getClaims().entrySet()) {
                    if (!"active".equals(claim.getKey()) && !"token_type".equals(claim.getKey())) {
                        out.put(claim.getKey(), claim.getValue());
                    }
                }
                return out;
            }
        }
        OAuth2AuthorizationService.StoredToken refresh = authorizations.findToken(
                OAuth2AuthorizationService.REFRESH_TOKEN, OAuth2Parameters.sha256(token));
        if (refresh == null || refresh.isUsed() || refresh.getExpiresAt() <= now
                || !liveGrant(refresh.getAuthorizationId(), now)) {
            return null;
        }
        OAuth2Authorization grant = authorizations.findById(refresh.getAuthorizationId());
        RegisteredClient owner = clients.findById(grant.getRegisteredClientId());
        if (owner == null) {
            return null;
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("active", Boolean.TRUE);
        out.put("token_type", "refresh_token");
        String[] bound = binding(OAuth2Parameters.sha256(token), now);
        if (bound != null) {
            out.put("cnf", Collections.<String, Object>singletonMap("jkt", bound[0]));
        }
        out.put("client_id", owner.getClientId());
        out.put("sub", grant.getPrincipalName());
        out.put("iss", issuer(request));
        if (!grant.getScopes().isEmpty()) {
            out.put("scope", OAuth2Parameters.scopes(grant.getScopes()));
        }
        out.put("exp", Long.valueOf(refresh.getExpiresAt() / 1000L));
        return out;
    }

    // ----------------------------------------------------------- user info

    /// This server's own protected resource honours a token's binding as a
    /// resource server does: a DPoP-bound token only with the DPoP scheme
    /// and a proof by its key, a certificate-bound one only with that
    /// certificate. Otherwise a stolen bound token would read the profile.
    private void checkUserInfoBinding(HttpServer.Request request, Jwt token, String presented,
            boolean dpopScheme) {
        Object cnf = token.getClaims().get("cnf");
        Object jkt = cnf instanceof Map ? ((Map) cnf).get("jkt") : null;
        Object x5t = cnf instanceof Map ? ((Map) cnf).get("x5t#S256") : null;
        if (x5t != null) {
            byte[] der = request.getPeerCertificate();
            if (der == null || !x5t.equals(Base64Url.encode(Crypto.sha256(der)))) {
                throw bearer(401, OAuth2ErrorCodes.INVALID_TOKEN,
                        "The token is bound to a TLS client certificate this request did not present");
            }
        }
        if (jkt == null) {
            if (dpopScheme) {
                throw bearer(401, OAuth2ErrorCodes.INVALID_TOKEN, "The DPoP scheme needs a token bound to a key");
            }
            return;
        }
        if (!dpopScheme) {
            throw bearer(401, OAuth2ErrorCodes.INVALID_TOKEN, "The token is bound to a key: send it with DPoP");
        }
        String thumbprint;
        try {
            thumbprint = dpop.verify(request.getHeader("DPoP"), request.getMethod(),
                    issuer(request) + settings.getOidcUserInfoEndpoint(), presented);
        } catch (JwtException bad) {
            Refusal refusal = bearer(401, "invalid_dpop_proof", bad.getMessage());
            refusal.initCause(bad);
            throw refusal;
        }
        if (!jkt.equals(thumbprint)) {
            throw bearer(401, "invalid_dpop_proof", "The DPoP proof is signed by another key");
        }
    }

    private HttpServer.Response userInfo(HttpServer.Request request) {
        if (!"GET".equals(request.getMethod()) && !"POST".equals(request.getMethod())) {
            throw new Refusal(405, OAuth2ErrorCodes.INVALID_REQUEST, "GET or POST");
        }
        String header = request.getHeader("Authorization");
        boolean dpopScheme = header != null && header.regionMatches(true, 0, "DPoP ", 0, 5);
        if (header == null || !(dpopScheme || header.regionMatches(true, 0, "Bearer ", 0, 7))) {
            throw new Refusal(401, null, null).header("WWW-Authenticate", "Bearer");
        }
        String presented = header.substring(dpopScheme ? 5 : 7).trim();
        Jwt token = readAccessToken(presented, clock.currentTimeMillis());
        if (token != null) {
            checkUserInfoBinding(request, token, presented, dpopScheme);
        }
        if (token == null) {
            throw bearer(401, OAuth2ErrorCodes.INVALID_TOKEN, "The access token is not valid");
        }
        String grant = grantOf(token);
        OAuth2Authorization authorization = grant == null ? null : authorizations.findById(grant);
        if (!issuer(request).equals(token.getIssuer()) || authorization == null
                || AuthorizationGrantType.CLIENT_CREDENTIALS.getValue().equals(
                        authorization.getAuthorizationGrantType())
                || !OAuth2Authorization.ACTIVE.equals(authorization.getStatus())
                || !authorization.getPrincipalName().equals(token.getSubject())) {
            // Another issuer's token, or one whose grant was revoked.
            throw bearer(401, OAuth2ErrorCodes.INVALID_TOKEN, "The access token is not valid");
        }
        if (!forThisServer(token, issuer(request))) {
            throw bearer(401, OAuth2ErrorCodes.INVALID_TOKEN, "The access token is not valid");
        }
        Set<String> scopes = OAuth2Parameters.scopes(token.getClaimAsString("scope"));
        if (!scopes.contains("openid")) {
            throw bearer(403, OAuth2ErrorCodes.INSUFFICIENT_SCOPE,
                    "The access token was not granted openid");
        }
        return json(200, userClaims(token.getSubject(), scopes));
    }

    /// Whether an access token names this server among those it is for: the issuer, the
    /// default audience -- what a token gets when its request named no `resource` -- or
    /// the address of the user info endpoint, which a client that wants one token for a
    /// resource server and for this endpoint names as a `resource` beside the other.
    ///
    /// A token whose request named resource servers is for those and nobody else; that is
    /// the point of naming them (RFC 8707). This endpoint used to answer it all the same,
    /// so any resource server handed a token that carried `openid` could bring it here
    /// and read the user's profile and email with it. A token customizer that replaces
    /// `aud` outright decides this too: it keeps one of the three in the claim, or its
    /// tokens are not for this endpoint.
    private boolean forThisServer(Jwt token, String issuer) {
        // Never null: a token with no `aud` has an empty list, and is for nobody.
        List<String> audience = token.getAudience();
        // A client registered with an audience of its own gets it in place of
        // the default, so its tokens are for this server under that name too.
        Object clientId = token.getClaims().get("client_id");
        RegisteredClient client = clientId instanceof String
                ? clients.findByClientId((String) clientId) : null;
        if (client != null && client.getAudience() != null && audience.contains(client.getAudience())) {
            return true;
        }
        return audience.contains(issuer)
                || defaultAudience != null && audience.contains(defaultAudience)
                || audience.contains(issuer + settings.getOidcUserInfoEndpoint());
    }

    private static Refusal bearer(int status, String code, String description) {
        return new Refusal(status, code, description).header("WWW-Authenticate",
                "Bearer error=\"" + code + "\", error_description=\"" + description + "\"");
    }

    // ---------------------------------------------------- the device grant

    private HttpServer.Response deviceAuthorization(HttpServer.Request request) {
        requireMethod(request, "POST");
        RegisteredClient client = authenticateClient(request, settings.getDeviceAuthorizationEndpoint());
        requireGrant(client, AuthorizationGrantType.DEVICE_CODE);
        Set<String> scopes = OAuth2Parameters.scopes(formParam(request, "scope"));
        if (!client.getScopes().containsAll(scopes)) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_SCOPE,
                    "A scope asked for is not one the client was registered with");
        }
        List<String> resources = resources(client,
                OAuth2Parameters.values(form(request), RESOURCE));
        Map<String, Object> asked = null;
        if (!resources.isEmpty()) {
            asked = new LinkedHashMap<String, Object>();
            asked.put(RESOURCE, new ArrayList<Object>(resources));
        }
        long now = clock.currentTimeMillis();
        purge(now);
        long ttl = client.getTokenSettings().getDeviceCodeTimeToLive();
        long expires = now + ttl * 1000L;
        OAuth2Authorization authorization = new OAuth2Authorization(OAuth2Parameters.random(16),
                client.getId(), "", AuthorizationGrantType.DEVICE_CODE.getValue(), scopes,
                OAuth2Authorization.PENDING, asked, now, expires);
        authorizations.save(authorization);
        String deviceCode = OAuth2Parameters.random(32);
        String userCode = newUserCode();
        authorizations.addToken(authorization.getId(), OAuth2AuthorizationService.DEVICE_CODE,
                OAuth2Parameters.sha256(deviceCode), expires);
        authorizations.addToken(authorization.getId(), OAuth2AuthorizationService.USER_CODE,
                OAuth2Parameters.sha256(userCode), expires);
        String shown = userCode.substring(0, 4) + "-" + userCode.substring(4);
        String page = issuer(request) + settings.getDeviceVerificationEndpoint();
        Map<String, Object> answer = new LinkedHashMap<String, Object>();
        answer.put("device_code", deviceCode);
        answer.put("user_code", shown);
        answer.put("verification_uri", page);
        answer.put("verification_uri_complete", page + "?user_code=" + shown);
        answer.put("expires_in", Long.valueOf(ttl));
        answer.put("interval", Long.valueOf(DEVICE_POLL_INTERVAL_SECONDS));
        return json(200, answer);
    }

    /// Eight letters of the user code alphabet, each chosen evenly: a byte is
    /// used only when it is below the largest multiple of twenty, so that no
    /// letter is likelier than another.
    static String newUserCode() {
        StringBuilder code = new StringBuilder(USER_CODE_LENGTH);
        int letters = USER_CODE_ALPHABET.length();
        int bound = 256 - 256 % letters;
        try {
            while (code.length() < USER_CODE_LENGTH) {
                byte[] random = Crypto.randomBytes(16);
                for (int iter = 0 ; iter < random.length && code.length() < USER_CODE_LENGTH ; iter++) {
                    int b = random[iter] & 0xff;
                    if (b < bound) {
                        code.append(USER_CODE_ALPHABET.charAt(b % letters));
                    }
                }
            }
        } catch (IOException err) {
            throw new IllegalStateException("The system has no source of random bytes: "
                    + err.getMessage(), err);
        }
        return code.toString();
    }

    /// A user code as it is stored: its letters, in upper case, and nothing a
    /// person might type between or around them.
    static String normalizeUserCode(String typed) {
        StringBuilder out = new StringBuilder();
        for (int iter = 0 ; typed != null && iter < typed.length() && out.length() < 64 ; iter++) {
            char c = typed.charAt(iter);
            if (c >= 'a' && c <= 'z') {
                c = (char) (c - ('a' - 'A'));
            }
            if (c >= 'A' && c <= 'Z') {
                out.append(c);
            }
        }
        return out.toString();
    }

    private Map<String, Object> redeemDeviceCode(HttpServer.Request request,
                                                 RegisteredClient client, long now) {
        requireGrant(client, AuthorizationGrantType.DEVICE_CODE);
        String deviceCode = formParam(request, "device_code");
        if (deviceCode == null || deviceCode.length() == 0) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST, "device_code is required");
        }
        String hash = OAuth2Parameters.sha256(deviceCode);
        OAuth2AuthorizationService.StoredToken stored = authorizations.findToken(
                OAuth2AuthorizationService.DEVICE_CODE, hash);
        OAuth2Authorization authorization = stored == null ? null
                : authorizations.findById(stored.getAuthorizationId());
        if (authorization == null || stored.isUsed()
                || !authorization.getRegisteredClientId().equals(client.getId())) {
            throw invalidGrant();
        }
        if (stored.getExpiresAt() <= now) {
            throw new Refusal(400, OAuth2ErrorCodes.EXPIRED_TOKEN,
                    "The device code has expired; start again");
        }
        if (!authorizations.pollToken(OAuth2AuthorizationService.DEVICE_CODE, hash, now,
                DEVICE_POLL_INTERVAL_SECONDS * 1000L)) {
            throw new Refusal(400, OAuth2ErrorCodes.SLOW_DOWN,
                    "Polling too often; wait five seconds longer between requests");
        }
        if (OAuth2Authorization.PENDING.equals(authorization.getStatus())) {
            throw new Refusal(400, OAuth2ErrorCodes.AUTHORIZATION_PENDING,
                    "The user has not answered yet");
        }
        if (OAuth2Authorization.DENIED.equals(authorization.getStatus())) {
            authorizations.remove(authorization.getId());
            throw new Refusal(400, OAuth2ErrorCodes.ACCESS_DENIED, "The user refused");
        }
        spendProof(request);
        if (!authorizations.consumeToken(OAuth2AuthorizationService.DEVICE_CODE, hash, now)) {
            throw invalidGrant();
        }
        return issue(request, client, authorization, authorization.getPrincipalName(),
                AuthorizationGrantType.DEVICE_CODE.getValue(), authorization.getScopes(), now, null);
    }

    /// Answers the device verification page for the signed-in user
    /// `authentication`: the form that takes a user code, the question that
    /// follows a right one, and the answer to that question.
    ///
    /// The chain's CSRF protection covers the two posts; the token to put in
    /// the forms is passed in.
    ///
    /// - `InsufficientAuthenticationException`: when nobody is signed in, so
    /// that the chain sends the browser to sign in and back
    ///
    /// @param authentication who is signed in; null for nobody
    /// @param csrfParameter the name of the CSRF form field, or null
    /// @param csrfToken its value
    public HttpServer.Response deviceVerification(HttpServer.Request request,
            Authentication authentication, String csrfParameter, String csrfToken) {
        return deviceVerification(request, authentication, csrfParameter, null, csrfToken);
    }

    /// [#deviceVerification(HttpServer.Request, Authentication, String, String)],
    /// told the header a CSRF token may come back in as well.
    ///
    /// The endpoint has two forms, and the request chooses. A browser gets the
    /// pages. A request that asks for JSON -- its `Accept` names
    /// `application/json` and not `text/html`, or its body is
    /// `application/json` -- gets the same three steps as data, so that an
    /// application that signed the user in itself can put its own screen in
    /// front of them:
    ///
    /// 1. `GET`: `{"csrf": {"headerName", "parameterName", "token"}}`, the
    ///    token a post must carry when the chain protects against CSRF.
    /// 2. `POST {"user_code": "..."}`: the question, as
    ///    `{"user_code", "client_id", "client_name", "scope", "principal",
    ///    "ticket"}`.
    /// 3. `POST {"user_code": "...", "ticket": "...", "decision": "approve"}`
    ///    or `"deny"`: `{"status": "approved"}` or `{"status": "denied"}`.
    ///
    /// Nothing is relaxed for it. The user must be signed in -- a request that
    /// is not is answered 401 `login_required` rather than sent to a login
    /// page -- the chain's CSRF protection covers both posts, each try at a
    /// code is counted, and an answer counts only with the ticket this server
    /// put in that session with the question, once. A code that is not valid
    /// is 400 `invalid_grant`, an answer without its ticket 400
    /// `invalid_request`, and too many tries 429 `slow_down`.
    ///
    /// @param csrfHeader the name of the header a CSRF token may be sent in,
    /// or null
    public HttpServer.Response deviceVerification(HttpServer.Request request,
            Authentication authentication, String csrfParameter, String csrfHeader,
            String csrfToken) {
        boolean json = asksForJson(request);
        if (authentication == null) {
            if (json) {
                // A program, which cannot use a login page: told so directly.
                return error(401, OAuth2ErrorCodes.LOGIN_REQUIRED, "Nobody is signed in", null);
            }
            throw new InsufficientAuthenticationException(
                    "Full authentication is required to approve a device");
        }
        try {
            return json ? verificationJson(request, authentication, csrfParameter, csrfHeader,
                    csrfToken) : verificationChecked(request, authentication, csrfParameter,
                    csrfToken);
        } catch (Refusal refusal) {
            return refusal.response();
        } catch (IllegalStateException failed) {
            System.err.println("cn1: the device verification page could not answer: "
                    + failed.getMessage());
            return json ? error(500, OAuth2ErrorCodes.SERVER_ERROR, "The server could not answer",
                    null) : page(500, "<p role=\"alert\">The server could not answer. Try "
                    + "again.</p>");
        }
    }

    /// Whether a request to the verification endpoint wants its JSON form.
    private static boolean asksForJson(HttpServer.Request request) {
        if (isJson(request.getHeader("Content-Type"))) {
            return true;
        }
        String accept = request.getHeader("Accept");
        return accept != null && contains(accept, "application/json")
                && !contains(accept, "text/html");
    }

    private static boolean isJson(String contentType) {
        return contentType != null && contentType.trim().regionMatches(true, 0,
                "application/json", 0, 16);
    }

    /// Whether `header` names `type`, in any case: a media type is ASCII, and
    /// is compared without folding either side.
    private static boolean contains(String header, String type) {
        for (int at = 0 ; at + type.length() <= header.length() ; at++) {
            if (header.regionMatches(true, at, type, 0, type.length())) {
                return true;
            }
        }
        return false;
    }

    /// What one step at the verification endpoint comes to, whichever form
    /// asked: the pages and the JSON are two ways of writing these down.
    private static final class Verification {
        static final int LIMITED = 0;
        static final int INVALID = 1;
        static final int QUESTION = 2;
        static final int NO_TICKET = 3;
        static final int APPROVED = 4;
        static final int DENIED = 5;

        final int outcome;
        long retryAfter;
        String typed;
        String ticket;
        String who;
        RegisteredClient client;
        OAuth2Authorization authorization;

        Verification(int outcome) {
            this.outcome = outcome;
        }
    }

    /// One post to the verification endpoint: a code looked up, or a question
    /// answered.
    ///
    /// @param typed the user code as sent
    /// @param decision `approve`, `deny`, or null for a lookup
    /// @param ticket what came back with the decision
    /// @param reask whether an answer without its ticket is turned into the
    /// question again, as the page does, rather than refused
    private Verification verify(HttpServer.Request request, Authentication authentication,
            String typed, String decision, String ticket, boolean reask) {
        if (decision != null && !"approve".equals(decision) && !"deny".equals(decision)) {
            throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST,
                    "The decision must be approve or deny");
        }
        typed = normalizeUserCode(typed);
        String who = authentication.getName();
        String hash = OAuth2Parameters.sha256(typed);
        HttpSession session = request.getSession(false);
        if (decision != null) {
            // An answer counts only from the question this server put to this
            // session: the ticket that went out with it comes back, once. The
            // chain's CSRF protection covers this form too, but a device handed
            // to whoever asks is not left to a setting an application may have
            // turned off.
            Object issued = session == null ? null : session.getAttribute(DEVICE_TICKET);
            if (session != null) {
                session.removeAttribute(DEVICE_TICKET);
            }
            if (!(issued instanceof String) || ticket == null
                    || !OAuth2Parameters.equalsConstantTime((String) issued, ticket + "." + hash)) {
                if (!reask) {
                    return new Verification(Verification.NO_TICKET);
                }
                decision = null;
            }
        }
        // Counted before the code is looked at, wrong or right: what is being
        // bounded is how many codes one user may try.
        boolean allowed = decision != null || (verificationLimiter != null
                ? verificationLimiter.tryAcquire("device-verification:" + who)
                : attempts.tryAcquire(who, clock.currentTimeMillis()));
        if (!allowed) {
            Verification limited = new Verification(Verification.LIMITED);
            long wait = verificationLimiter != null
                    ? verificationLimiter.retryAfterSeconds("device-verification:" + who)
                    : attempts.windowMillis / 1000L;
            limited.retryAfter = wait < 1 ? 1 : wait;
            return limited;
        }
        long now = clock.currentTimeMillis();
        OAuth2AuthorizationService.StoredToken stored = typed.length() == USER_CODE_LENGTH
                ? authorizations.findToken(OAuth2AuthorizationService.USER_CODE, hash) : null;
        OAuth2Authorization authorization = stored == null || stored.isUsed()
                || stored.getExpiresAt() <= now ? null
                : authorizations.findById(stored.getAuthorizationId());
        RegisteredClient client = authorization == null ? null
                : clients.findById(authorization.getRegisteredClientId());
        if (client == null || !OAuth2Authorization.PENDING.equals(authorization.getStatus())) {
            return new Verification(Verification.INVALID);
        }
        if (decision == null) {
            if (session == null) {
                // An answer that arrived with no session at all -- a user signed
                // in by credentials on the request itself, or one whose session
                // ended while the question was on their screen. It was discarded
                // above like any answer without its ticket; the question it is
                // asked instead needs somewhere to keep the new one.
                session = request.getSession(true);
            }
            Verification question = new Verification(Verification.QUESTION);
            question.ticket = OAuth2Parameters.random(32);
            session.setAttribute(DEVICE_TICKET, question.ticket + "." + hash);
            question.typed = typed;
            question.who = who;
            question.client = client;
            question.authorization = authorization;
            return question;
        }
        boolean approve = "approve".equals(decision);
        // The code is used up by one statement, and only the request that used
        // it up answers the grant.
        if (!authorizations.consumeToken(OAuth2AuthorizationService.USER_CODE, hash, now)) {
            return new Verification(Verification.INVALID);
        }
        Map<String, Object> attributes = new LinkedHashMap<String, Object>();
        long authTime = authTime(request);
        if (authTime >= 0) {
            attributes.put("auth_time", Long.valueOf(authTime));
        }
        String sid = sessionSid(request, client);
        if (sid != null) {
            attributes.put("sid", sid);
        }
        List<Object> amr = authMethods(request);
        if (amr != null) {
            attributes.put("amr", amr);
        }
        attributes.put("authorities", authorities(authentication));
        Object resource = authorization.getAttribute(RESOURCE);
        if (resource != null) {
            // What the device asked the tokens to be for is part of the grant.
            attributes.put(RESOURCE, resource);
        }
        if (!authorizations.decide(authorization.getId(), approve, who, attributes)) {
            return new Verification(Verification.INVALID);
        }
        return new Verification(approve ? Verification.APPROVED : Verification.DENIED);
    }

    private HttpServer.Response verificationChecked(HttpServer.Request request,
            Authentication authentication, String csrfParameter, String csrfToken) {
        String hidden = csrfParameter == null || csrfToken == null ? ""
                : "<input type=\"hidden\" name=\"" + escape(csrfParameter) + "\" value=\""
                        + escape(csrfToken) + "\">\n";
        String action = escape(settings.getDeviceVerificationEndpoint());
        if ("GET".equals(request.getMethod())) {
            return page(200, codeForm(action, hidden,
                    normalizeUserCode(request.queryParam("user_code")), null));
        }
        requireMethod(request, "POST");
        Verification step = verify(request, authentication, param(request, "user_code"),
                param(request, "decision"), param(request, "ticket"), true);
        switch (step.outcome) {
            case Verification.LIMITED:
                return page(429, "<p role=\"alert\">Too many codes were tried. "
                        + "Wait a few minutes and try again.</p>")
                        .header("Retry-After", String.valueOf(step.retryAfter));
            case Verification.QUESTION:
                return page(200, question(step, action, hidden));
            case Verification.APPROVED:
                return page(200, "<h2>Device approved</h2>\n<p>You can go back to it now.</p>\n");
            case Verification.DENIED:
                return page(200, "<h2>Device refused</h2>\n<p>Nothing was given access.</p>\n");
            default:
                return page(200, codeForm(action, hidden, "",
                        "That code is not valid, or has expired. Check the device and try "
                        + "again."));
        }
    }

    /// The question, naming who is asking: a code somebody else sent the user
    /// is for a device of theirs, and this is where the user sees it.
    private static String question(Verification step, String action, String hidden) {
        StringBuilder body = new StringBuilder();
        body.append("<h2>Sign in a device</h2>\n<p><strong>").append(escape(
                step.client.getClientName())).append("</strong> is asking to act as <strong>")
            .append(escape(step.who)).append("</strong>");
        if (!step.authorization.getScopes().isEmpty()) {
            body.append(", with: ").append(escape(OAuth2Parameters.scopes(
                    step.authorization.getScopes())));
        }
        body.append(".</p>\n<p>Approve only if you started this on a device of your own, and "
                + "the code it shows is ").append(step.typed.substring(0, 4)).append('-')
                .append(step.typed.substring(4)).append(".</p>\n<form method=\"post\" action=\"")
                .append(action).append("\">\n").append(hidden)
                .append("<input type=\"hidden\" name=\"ticket\" value=\"").append(step.ticket)
                .append("\">\n")
                .append("<input type=\"hidden\" name=\"user_code\" value=\"").append(step.typed)
                .append("\">\n<button type=\"submit\" name=\"decision\" value=\"approve\">Approve"
                    + "</button>\n<button type=\"submit\" name=\"decision\" value=\"deny\">Deny"
                    + "</button>\n</form>\n");
        return body.toString();
    }

    /// The verification endpoint for a request that asked for JSON; see
    /// [#deviceVerification(HttpServer.Request, Authentication, String, String, String)].
    private HttpServer.Response verificationJson(HttpServer.Request request,
            Authentication authentication, String csrfParameter, String csrfHeader,
            String csrfToken) {
        Map<String, Object> answer = new LinkedHashMap<String, Object>();
        if ("GET".equals(request.getMethod())) {
            if (csrfToken != null) {
                Map<String, Object> csrf = new LinkedHashMap<String, Object>();
                if (csrfHeader != null) {
                    csrf.put("headerName", csrfHeader);
                }
                if (csrfParameter != null) {
                    csrf.put("parameterName", csrfParameter);
                }
                csrf.put("token", csrfToken);
                answer.put("csrf", csrf);
            }
            return frameless(json(200, answer));
        }
        requireMethod(request, "POST");
        Map sent = null;
        if (isJson(request.getHeader("Content-Type"))) {
            try {
                sent = Json.parseObject(request.getBody());
            } catch (IOException malformed) {
                sent = null;
            } catch (RuntimeException malformed) {
                sent = null;
            }
            if (sent == null) {
                throw new Refusal(400, OAuth2ErrorCodes.INVALID_REQUEST,
                        "The body is not a JSON object");
            }
        }
        Verification step = verify(request, authentication, text(request, sent, "user_code"),
                text(request, sent, "decision"), text(request, sent, "ticket"), false);
        switch (step.outcome) {
            case Verification.LIMITED:
                return frameless(error(429, OAuth2ErrorCodes.SLOW_DOWN,
                        "Too many codes were tried; wait and try again", null)
                        .header("Retry-After", String.valueOf(step.retryAfter)));
            case Verification.QUESTION:
                answer.put("user_code", step.typed.substring(0, 4) + "-"
                        + step.typed.substring(4));
                answer.put("client_id", step.client.getClientId());
                answer.put("client_name", step.client.getClientName());
                answer.put("scope", OAuth2Parameters.scopes(step.authorization.getScopes()));
                answer.put("principal", step.who);
                answer.put("ticket", step.ticket);
                return frameless(json(200, answer));
            case Verification.NO_TICKET:
                return frameless(error(400, OAuth2ErrorCodes.INVALID_REQUEST, "The answer does "
                        + "not carry the ticket of the question it answers; look the code up "
                        + "again", null));
            case Verification.APPROVED:
                answer.put("status", "approved");
                return frameless(json(200, answer));
            case Verification.DENIED:
                answer.put("status", "denied");
                return frameless(json(200, answer));
            default:
                return frameless(error(400, OAuth2ErrorCodes.INVALID_GRANT,
                        "That code is not valid, or has expired", null));
        }
    }

    /// A field of a JSON body, as text; of the form or the query when the
    /// request sent no JSON. Null when it is absent or is not text.
    private static String text(HttpServer.Request request, Map sent, String name) {
        if (sent == null) {
            return param(request, name);
        }
        Object value = sent.get(name);
        return value instanceof String ? (String) value : null;
    }

    /// `response`, never to be shown in a frame: it is an answer about a
    /// signed-in user, as the pages are.
    private static HttpServer.Response frameless(HttpServer.Response response) {
        return response.header("Content-Security-Policy", "frame-ancestors 'none'");
    }

    private static String codeForm(String action, String hidden, String code, String problem) {
        return "<h2>Sign in a device</h2>\n"
                + (problem == null ? "" : "<p role=\"alert\">" + problem + "</p>\n")
                + "<form method=\"post\" action=\"" + action + "\">\n" + hidden
                + "<p><label for=\"user_code\">The code shown on the device</label>\n"
                + "<input type=\"text\" id=\"user_code\" name=\"user_code\" value=\""
                + escape(code) + "\" required autofocus autocomplete=\"off\" "
                + "autocapitalize=\"characters\"></p>\n"
                + "<button type=\"submit\">Continue</button>\n</form>\n";
    }

    private static HttpServer.Response page(int status, String body) {
        return page(status, "Sign in a device", body);
    }

    private static HttpServer.Response page(int status, String title, String body) {
        Map<String, Object> headers = new LinkedHashMap<String, Object>();
        headers.put("Cache-Control", "no-store");
        // Beside the chain's own X-Frame-Options, and there even if the chain
        // turned that off: this page asks a signed-in user to press a button.
        headers.put("Content-Security-Policy", "frame-ancestors 'none'");
        return new HttpServer.Response(status, "text/html; charset=utf-8", OAuth2Parameters.utf8(
                "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n"
                + "<title>" + title + "</title>\n</head>\n<body>\n" + body
                + "</body>\n</html>\n"), headers);
    }

    private static String escape(String value) {
        StringBuilder sb = new StringBuilder(value.length() + 8);
        for (int iter = 0 ; iter < value.length() ; iter++) {
            char c = value.charAt(iter);
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&#39;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    /// Wrong codes one user may try: ten in five minutes, counted here.
    private static final class Attempts {
        private final int limit;
        private final long windowMillis;
        private final Map<String, long[]> windows = new HashMap<String, long[]>();

        Attempts(int limit, long windowMillis) {
            this.limit = limit;
            this.windowMillis = windowMillis;
        }

        synchronized boolean tryAcquire(String key, long now) {
            if (windows.size() > 10000) {
                // Bounded: under a flood, forgetting everybody's count is
                // better than keeping one per name ever seen.
                windows.clear();
            }
            long[] window = windows.get(key);
            if (window == null || now - window[0] >= windowMillis) {
                window = new long[] {now, 0};
                windows.put(key, window);
            }
            window[1]++;
            return window[1] <= limit;
        }
    }

    // ------------------------------------------------------------ answering

    private static String param(HttpServer.Request request, String name) {
        try {
            return request.param(name);
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    private static void requireMethod(HttpServer.Request request, String method) {
        if (!method.equals(request.getMethod())) {
            throw new Refusal(405, OAuth2ErrorCodes.INVALID_REQUEST, "This endpoint takes "
                    + method).header("Allow", method);
        }
    }

    private static HttpServer.Response json(int status, Map<String, Object> body) {
        Map<String, Object> headers = new LinkedHashMap<String, Object>();
        // RFC 6749 5.1: nothing that holds a token may be kept by a cache.
        headers.put("Cache-Control", "no-store");
        headers.put("Pragma", "no-cache");
        return new HttpServer.Response(status, "application/json", OAuth2Parameters.utf8(
                Json.write(body)), headers);
    }

    private static HttpServer.Response error(int status, String code, String description,
                                             Map<String, Object> extra) {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        if (code != null) {
            body.put("error", code);
            if (description != null) {
                body.put("error_description", description);
            }
        }
        HttpServer.Response response = json(status, body);
        if (extra != null) {
            for (Map.Entry<String, Object> header : extra.entrySet()) {
                response = response.header(header.getKey(), String.valueOf(header.getValue()));
            }
        }
        return response;
    }

    /// An endpoint's refusal, on its way out as an OAuth2 error.
    private static final class Refusal extends RuntimeException {
        private final int status;
        private final String code;
        private final String description;
        private final Map<String, Object> headers = new LinkedHashMap<String, Object>();

        Refusal(int status, String code, String description) {
            this(status, code, description, null);
        }

        Refusal(int status, String code, String description, Throwable cause) {
            super(code);
            if (cause != null) {
                // Only when there is one: a cause set to null here could not
                // be set later by initCause.
                initCause(cause);
            }
            this.status = status;
            this.code = code;
            this.description = description;
        }

        Refusal header(String name, String value) {
            headers.put(name, value);
            return this;
        }

        HttpServer.Response response() {
            return error(status, code, description, headers);
        }
    }

    private static final class AnyTime implements OAuth2TokenValidator<Jwt> {
        @Override
        public OAuth2TokenValidatorResult validate(Jwt token) {
            return OAuth2TokenValidatorResult.success();
        }
    }
}
