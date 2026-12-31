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

import com.codename1.backend.security.crypto.JwkSource;
import com.codename1.backend.security.crypto.PasswordEncoder;
import com.codename1.backend.security.oauth2.jwt.DefaultJwtEncoder;
import com.codename1.backend.security.oauth2.jwt.JwtEncoder;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerKeys;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerSettings;
import com.codename1.backend.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationService;
import com.codename1.backend.security.oauth2.server.authorization.OAuth2AuthorizationServer;
import com.codename1.backend.security.oauth2.server.authorization.OAuth2AuthorizationService;
import com.codename1.backend.security.oauth2.server.authorization.OAuth2TokenCustomizer;
import com.codename1.backend.security.oauth2.server.authorization.OidcUserInfoMapper;
import com.codename1.backend.security.oauth2.server.authorization.RegisteredClientRepository;
import com.codename1.backend.security.ratelimit.RateLimiter;
import java.io.IOException;

/// Makes the server an OAuth2 authorization server and OpenID Connect
/// provider.
///
/// ```java
/// @Bean
/// SecurityFilterChain web(HttpSecurity http) {
///     http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
///         .formLogin(Customizer.withDefaults())
///         .authorizationServer(Customizer.withDefaults());
///     return http.build();
/// }
///
/// @Bean
/// RegisteredClientRepository clients() {
///     return new InMemoryRegisteredClientRepository(RegisteredClient.withId("app")
///             .clientId("acme-app")
///             .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
///             .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
///             .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
///             .redirectUri("com.acme.app:/oauth2redirect")
///             .scope("openid").scope("profile").build());
/// }
/// ```
///
/// ## Endpoints
///
/// | Path | |
/// |---|---|
/// | `GET /oauth2/authorize` | the authorization endpoint, for the signed-in user |
/// | `POST /oauth2/token` | the token endpoint |
/// | `GET /oauth2/jwks` | the public halves of the signing keys |
/// | `POST /oauth2/revoke` | revocation (RFC 7009) |
/// | `POST /oauth2/device_authorization` | starts a device grant (RFC 8628) |
/// | `/oauth2/device_verification` | the page where the signed-in user types the device's code, and the same steps as JSON for a request that asks for it |
/// | `GET /userinfo` | the user's claims, for an access token granted `openid` |
/// | `GET /.well-known/openid-configuration`, `/.well-known/oauth-authorization-server` | the metadata |
///
/// The paths can be changed, and the issuer must be given outside a
/// development profile; see [AuthorizationServerSettings].
///
/// ## Signing in
///
/// The authorization endpoint and the device verification page are for a
/// signed-in user, and how a user signs in is whatever else the chain
/// declares: `formLogin`, `oauth2Login`, a second factor. A browser that
/// arrives signed out is sent to sign in and comes back to the request it
/// made. A client that is not a browser -- its `Accept` does not name
/// `text/html` -- is answered `401` with `login_required` instead.
///
/// ## Grants
///
/// - `authorization_code`, with PKCE: required of a public client, and S256
///   only. A code works once, for five minutes; presenting one again later
///   revokes what its use was issued. (Presented twice within ten seconds --
///   a retry, or two processes handed one request -- one is answered and the
///   other refused, and nothing is revoked.) The redirect address must be one the
///   client registered, exactly -- see
///   [com.codename1.backend.security.oauth2.server.authorization.RegisteredClient]
///   -- and a request whose client or address is wrong is answered with a 400
///   and never a redirect.
/// - `refresh_token`: opaque, stored as a hash, replaced on every use; using
///   one that was replaced revokes the grant, with the same ten seconds'
///   allowance for a client that refreshes twice at once. A public client is issued one
///   too -- the rotation is what protects it there.
/// - `client_credentials`, for a client with a secret.
/// - `urn:ietf:params:oauth:grant-type:device_code`: the device shows a code
///   of eight letters, the user types it at the verification page, is asked
///   -- by name -- whether to let that client in, and approves; the answer
///   counts only from the question this server put to that session. The
///   device's polling is answered `authorization_pending`,
///   `slow_down`, `access_denied` or `expired_token` until it is.
///
/// A client is never granted a scope it was not registered with. Unless the
/// client's settings or [#authorizationConsent] ask for one, there is no
/// consent page: registering a client with a scope is the consent. Where one
/// is asked for, the user sees the client's name, where it will send them and
/// each scope it asked for, and the grant carries only the scopes they left
/// ticked; `prompt=none` is then answered `consent_required`.
///
/// ## Client registration
///
/// Off unless [#clientRegistration] turns it on. Clients then register
/// themselves (RFC 7591) at `/oauth2/register`, which the metadata names as
/// `registration_endpoint`; each is a public PKCE client that must ask for
/// consent, saved in the client repository.
///
/// ## Tokens and keys
///
/// An access token is a JWT of type `at+jwt` (RFC 9068). Its `aud` is the
/// resource server it is for: what the request named with the `resource`
/// parameter (RFC 8707) -- at the authorization endpoint, the device
/// authorization endpoint or the token endpoint, where it may only narrow what
/// the grant was made for -- or else the server's default audience, which is
/// the issuer unless
/// [AuthorizationServerSettings.Builder#defaultAudience] or
/// `cn1.security.authorizationserver.audience` says otherwise. A client
/// registered with resources may ask for those only; `invalid_target` answers
/// anything else. `/userinfo` answers a token that is for this server -- the
/// default audience, or the address of `/userinfo` named as a resource -- and
/// not one made only for other resource servers. The client the token was
/// issued to is its `client_id`
/// claim. An ID token is for the client, and its `aud` is the client id: it
/// carries
/// `nonce`, `auth_time`, `azp` and `at_hash`, and both are signed RS256 -- or
/// ES256 when the signing key is a P-256 one. The keys are the application's
/// [JwkSource] bean, or the files named by
/// `cn1.security.authorizationserver.jwk.keys`; see [AuthorizationServerKeys],
/// which is also how an application signs tokens of its own with them.
///
/// Access tokens are verified by their signature alone, anywhere: revoking a
/// grant stops its refresh token and its answers at `/userinfo`, and an
/// access token already issued stays good until it expires. Keep them short.
///
/// ## What is kept, and where
///
/// The clients are the application's [RegisteredClientRepository] bean. The
/// grants are its [OAuth2AuthorizationService] bean; without one they are kept
/// in this process, which a line at start-up says, and are lost when it stops
/// and unknown to any other process. Client secrets are compared through the
/// application's [PasswordEncoder] bean, or the one given to
/// [#clientSecretEncoder]. With neither, a server whose clients are all known
/// when it starts -- an
/// [com.codename1.backend.security.oauth2.server.authorization.InMemoryRegisteredClientRepository]
/// -- does not start if one of them has a secret. One whose clients are in a
/// table starts, says once that it cannot check secrets, and refuses a client
/// that presents one with `invalid_client`.
///
/// ## Client authentication and introspection
///
/// A confidential client authenticates with its secret or, when it lists
/// `private_key_jwt`, with a JWT signed by a key from its `jwks` or
/// `jwkSetUrl` (RFC 7523); each assertion is accepted once. RFC 7662
/// introspection answers at `/oauth2/introspect`, to the client a token was
/// issued to and to clients flagged `introspectAnyToken`. A client whose
/// [com.codename1.backend.security.oauth2.server.authorization.TokenSettings]
/// asks for reference access tokens gets opaque ones, kept here and verified
/// by introspection. A client may push its authorization request to
/// `/oauth2/par` (RFC 9126) and send the browser with the `request_uri` it
/// gets back; [com.codename1.backend.security.oauth2.server.authorization.ClientSettings]
/// can require that.
///
/// A token request carrying a DPoP proof (RFC 9449) gets tokens bound to the
/// proof's key: the access token names it in `cnf.jkt`, and a refresh token
/// issued with it is refreshed only with a proof by the same key. The server
/// sends no `DPoP-Nonce`, and remembers used proofs in this process alone,
/// so behind a load balancer a proof replayed to another node is stopped only
/// by its one-minute window.
///
/// OpenID Connect logout: `/connect/logout` is the end-session endpoint
/// (RP-Initiated Logout 1.0), which needs an `id_token_hint` and sends the
/// browser only to a post-logout redirect URI the client registered. Ending
/// a session there, or at `/logout`, posts a logout token (Back-Channel
/// Logout 1.0) to every client that signed in under it and registered a
/// back-channel logout URI. Delivery is best effort: one attempt, no retry.
///
/// Mutual TLS (RFC 8705): a client registered with `tls_client_auth` is
/// authenticated by a certificate a trusted CA issued, matched by its subject
/// or a subject alternative name, and one registered with
/// `self_signed_tls_client_auth` by a certificate whose key is one of its
/// registered keys. `TokenSettings.x509CertificateBoundAccessTokens` binds its
/// access tokens to that certificate (`cnf.x5t#S256`). The certificate is the
/// one [com.codename1.backend.HttpServer.Request#getPeerCertificate] answers:
/// the TLS handshake's, or a trusted proxy's forwarded one. A refresh token is
/// not bound to the certificate.
///
/// ## Not here
///
/// Remembered consent, the RFC 7592 registration management endpoint,
/// `client_secret_jwt` (secrets are kept only as hashes), `mtls_endpoint_aliases`,
/// DPoP nonces and `dpop_jkt` at the authorization endpoint,
/// JWT-secured authorization requests, encrypted tokens, the implicit and
/// password grants, and front-channel logout.
public final class AuthorizationServerConfigurer extends SecurityConfigurer {
    /// The setting that holds how many device codes one user may try at the
    /// verification page in one window; 10 unless set.
    public static final String DEVICE_VERIFICATION_ATTEMPTS =
            "cn1.security.authorizationserver.device.verificationAttempts";
    /// The setting that holds the length of that window in seconds; 300
    /// unless set.
    public static final String DEVICE_VERIFICATION_WINDOW =
            "cn1.security.authorizationserver.device.verificationWindowSeconds";

    private AuthorizationServerSettings settings;
    private RegisteredClientRepository clients;
    private OAuth2AuthorizationService authorizations;
    private JwkSource keys;
    private JwtEncoder encoder;
    private PasswordEncoder secrets;
    private OAuth2TokenCustomizer customizer;
    private com.codename1.backend.security.oauth2.server.authorization.RedirectUriValidator
            redirectUriValidator;
    private com.codename1.backend.security.oauth2.server.authorization.PrincipalAttributes
            principalAttributes;
    private OidcUserInfoMapper userInfo;
    private RateLimiter verificationLimiter;
    private Clock clock;
    private com.codename1.backend.security.oauth2.server.authorization.ClientRegistrationPolicy
            registration;
    private com.codename1.backend.security.oauth2.server.authorization.AuthorizationConsentPolicy
            consent;
    private String consentPage;

    AuthorizationServerConfigurer() {
    }

    /// The issuer and the paths; see [AuthorizationServerSettings].
    public AuthorizationServerConfigurer settings(AuthorizationServerSettings settings) {
        this.settings = settings;
        return this;
    }

    /// The clients, in place of the application's bean.
    public AuthorizationServerConfigurer registeredClientRepository(
            RegisteredClientRepository registeredClientRepository) {
        this.clients = registeredClientRepository;
        return this;
    }

    /// Where grants are kept, in place of the application's bean.
    public AuthorizationServerConfigurer authorizationService(
            OAuth2AuthorizationService authorizationService) {
        this.authorizations = authorizationService;
        return this;
    }

    /// The signing keys, the first of them signing, in place of the
    /// application's bean and the configuration.
    public AuthorizationServerConfigurer jwkSource(JwkSource jwkSource) {
        this.keys = jwkSource;
        return this;
    }

    /// What signs, in place of the application's bean. It must sign with the
    /// keys of [#jwkSource].
    public AuthorizationServerConfigurer jwtEncoder(JwtEncoder jwtEncoder) {
        this.encoder = jwtEncoder;
        return this;
    }

    /// What client secrets were encoded with, in place of the application's
    /// [PasswordEncoder] bean.
    public AuthorizationServerConfigurer clientSecretEncoder(PasswordEncoder passwordEncoder) {
        this.secrets = passwordEncoder;
        return this;
    }

    /// Changes the claims of every token before it is signed.
    public AuthorizationServerConfigurer tokenCustomizer(OAuth2TokenCustomizer tokenCustomizer) {
        this.customizer = tokenCustomizer;
        return this;
    }

    /// What the server says of a user; see [OidcUserInfoMapper].
    public AuthorizationServerConfigurer userInfoMapper(OidcUserInfoMapper userInfoMapper) {
        this.userInfo = userInfoMapper;
        return this;
    }

    /// What bounds how many device codes one user may try at the verification
    /// page, in place of what the application's [RateLimiter] bean would
    /// count and of the count kept in this process.
    ///
    /// Ten tries in five minutes are allowed unless
    /// `cn1.security.authorizationserver.device.verificationAttempts` and
    /// `cn1.security.authorizationserver.device.verificationWindowSeconds`
    /// say otherwise. With no limiter they are counted in this process. With
    /// one [RateLimiter] bean they are counted wherever it counts -- a
    /// [com.codename1.backend.security.ratelimit.JdbcRateLimiter] makes that
    /// every process -- in a limiter the bean derives, with that limit; see
    /// [RateLimiter#derive]. A limiter given here, or a bean that derives
    /// none, counts by its own limit, and setting the two keys as well is
    /// then refused when the chain is built, since they would decide nothing.
    ///
    /// Of several [RateLimiter] beans the one marked `@Primary` is used. With
    /// none marked, or more than one, the chain is refused when it is built
    /// and the message names the beans; mark one, or pass the one meant here.
    public AuthorizationServerConfigurer deviceVerificationRateLimiter(RateLimiter rateLimiter) {
        this.verificationLimiter = rateLimiter;
        return this;
    }

    /// Turns on client registration (RFC 7591) at
    /// [AuthorizationServerSettings#getClientRegistrationEndpoint], for
    /// clients that register themselves -- an MCP client is the usual one.
    /// Off unless called. The policy names the scopes a registered client may
    /// have and is the hook that validates and limits each registration; what
    /// a registered client always is (public, PKCE, consent on every
    /// authorization, loopback or https redirects) is listed on
    /// [com.codename1.backend.security.oauth2.server.authorization.ClientRegistrationPolicy].
    ///
    /// The endpoint is advertised as `registration_endpoint` in the server's
    /// metadata, takes no CSRF token (a client calls it, not a browser
    /// session), and saves each client in the repository -- which must keep
    /// them outside this process, such as a `JdbcRegisteredClientRepository`;
    /// the in-memory one is refused when the chain is built.
    public AuthorizationServerConfigurer clientRegistration(
            com.codename1.backend.security.oauth2.server.authorization.ClientRegistrationPolicy
                    policy) {
        this.registration = policy;
        return this;
    }

    /// Replaces the check of an authorization request's `redirect_uri`, as
    /// Spring Authorization Server's authentication validator does; see
    /// [com.codename1.backend.security.oauth2.server.authorization.RedirectUriValidator].
    public AuthorizationServerConfigurer redirectUriValidator(
            com.codename1.backend.security.oauth2.server.authorization.RedirectUriValidator
                    validator) {
        this.redirectUriValidator = validator;
        return this;
    }

    /// Records facts about the signed-in principal on each authorization, for a token
    /// customizer to read; what Spring's stored `Authentication` was used for. See
    /// [com.codename1.backend.security.oauth2.server.authorization.PrincipalAttributes].
    public AuthorizationServerConfigurer principalAttributes(
            com.codename1.backend.security.oauth2.server.authorization.PrincipalAttributes
                    attributes) {
        this.principalAttributes = attributes;
        return this;
    }

    /// Asks the signed-in user to approve an authorization on a consent page
    /// before a code is issued: for every client whose `ClientSettings` sets
    /// `requireAuthorizationConsent` (every registered client does), and for
    /// any other the policy picks. The grant carries exactly the scopes the
    /// user left ticked.
    ///
    /// @param policy which further authorizations to ask about, or null
    /// @param consentPage the application's own consent page, or null for the
    /// built-in one; see
    /// [OAuth2AuthorizationServer#authorizationConsent] for what it is sent
    /// and must post back
    public AuthorizationServerConfigurer authorizationConsent(
            com.codename1.backend.security.oauth2.server.authorization.AuthorizationConsentPolicy
                    policy, String consentPage) {
        this.consent = policy;
        this.consentPage = consentPage;
        return this;
    }

    /// The clock every lifetime is measured on; for tests.
    public AuthorizationServerConfigurer clock(Clock clock) {
        this.clock = clock;
        return this;
    }

    private AuthorizationServerSettings settings() {
        if (settings == null) {
            settings = AuthorizationServerSettings.builder().build();
        }
        return settings;
    }

    /// Records credential checks without retaining the configurer or its stores.
    private static final class AuthenticationTime implements SessionSignIn.Listener {
        private final Clock clock;

        AuthenticationTime(Clock clock) {
            this.clock = clock;
        }

        @Override
        public boolean requested(com.codename1.backend.HttpServer.Request request) {
            return false;
        }

        @Override
        public void success(com.codename1.backend.HttpServer.Request request,
                Authentication authentication, boolean requested, boolean secondFactor) {
            com.codename1.backend.HttpSession session = request.getSession(false);
            if (session != null) {
                session.setAttribute(OAuth2AuthorizationServer.AUTH_TIME,
                        Long.valueOf(clock.currentTimeMillis() / 1000L));
                String methods = OAuth2AuthorizationServer.authMethods(authentication,
                        secondFactor);
                if (methods != null) {
                    session.setAttribute(OAuth2AuthorizationServer.AUTH_METHODS, methods);
                } else {
                    // Not the earlier check's methods: this one replaced it.
                    session.removeAttribute(OAuth2AuthorizationServer.AUTH_METHODS);
                }
            }
        }

        @Override
        public void failure(com.codename1.backend.HttpServer.Request request) {
        }
    }

    @Override
    public void init(HttpSecurity http) {
        AuthorizationServerSettings s = settings();
        http.addSignInListener(new AuthenticationTime(clock == null ? Clock.SYSTEM : clock));
        // What a client calls as itself carries no session to ride on: its
        // credentials, or a bearer token, are in the request.
        CsrfConfigurer csrf = http.getConfigurer(CsrfConfigurer.class);
        if (csrf != null) {
            csrf.ignoringRequestMatchers(
                    AntPathRequestMatcher.antMatcher("POST", s.getTokenEndpoint()),
                    AntPathRequestMatcher.antMatcher("POST", s.getTokenRevocationEndpoint()),
                    AntPathRequestMatcher.antMatcher("POST", s.getTokenIntrospectionEndpoint()),
                    AntPathRequestMatcher.antMatcher("POST", s.getPushedAuthorizationRequestEndpoint()),
                    AntPathRequestMatcher.antMatcher("POST", s.getDeviceAuthorizationEndpoint()),
                    AntPathRequestMatcher.antMatcher("POST", s.getOidcUserInfoEndpoint()),
                    AntPathRequestMatcher.antMatcher("POST", s.getClientRegistrationEndpoint()),
                    // Its id_token_hint is the proof a forged request lacks.
                    AntPathRequestMatcher.antMatcher("POST", s.getEndSessionEndpoint()));
        }
        // A user signing out at /logout notifies the clients the session
        // signed in to. Added now, ahead of the handler that invalidates the
        // session, where the clients are listed; the server is made later.
        // Through the hooks, never getConfigurer(LogoutConfigurer.class): that
        // would link the logout filter into every authorization server.
        http.logoutHooks().early.add(backChannel);
    }

    private final Forwarding backChannel = new Forwarding();

    /// Stands in for the server's back-channel handler until the server exists.
    private static final class Forwarding implements LogoutHandler {
        private LogoutHandler target;

        @Override
        public void logout(com.codename1.backend.HttpServer.Request request, Authentication authentication) {
            if (target != null) {
                target.logout(request, authentication);
            }
        }
    }

    /// Runs the server's logout handlers, read when it runs: the logout
    /// configurer fills the list after this configurer is set up. A server
    /// with no logout configured has none, and then the clients are told and
    /// the session ends here.
    private static final class AllHandlers implements LogoutHandler {
        private final java.util.List<LogoutHandler> handlers;
        private final LogoutHandler backChannel;

        AllHandlers(java.util.List<LogoutHandler> handlers, LogoutHandler backChannel) {
            this.handlers = handlers;
            this.backChannel = backChannel;
        }

        @Override
        public void logout(com.codename1.backend.HttpServer.Request request, Authentication authentication) {
            if (handlers.isEmpty()) {
                backChannel.logout(request, authentication);
                com.codename1.backend.HttpSession session = request.getSession(false);
                if (session != null) {
                    session.invalidate();
                }
                return;
            }
            for (LogoutHandler handler : handlers) {
                handler.logout(request, authentication);
            }
        }
    }

    /// What a server with no [PasswordEncoder] does about its clients'
    /// secrets. Clients that are all known now are checked now, and one with a
    /// secret stops the start: every request it made would be refused, and a
    /// log line per request is a poor way to learn that. Clients kept
    /// somewhere they can be added to later cannot be checked, so the start is
    /// told once what will happen to one that has a secret.
    ///
    /// No encoder is assumed in either case: one named here would be in every
    /// authorization server, whether or not a client of it has a secret.
    private static void requireNoSecrets(RegisteredClientRepository clients) {
        java.util.List<
                com.codename1.backend.security.oauth2.server.authorization.RegisteredClient> all =
                clients.findAll();
        if (all == null) {
            System.err.println("cn1: the authorization server has no PasswordEncoder, so a "
                    + "registered client that authenticates with a secret will be refused with "
                    + "invalid_client. Declare a PasswordEncoder bean, or call "
                    + "clientSecretEncoder(...) on the authorizationServer() configurer; a "
                    + "server whose clients are all public needs neither.");
            return;
        }
        for (com.codename1.backend.security.oauth2.server.authorization.RegisteredClient client
                : all) {
            if (client.getClientSecret() != null) {
                throw new IllegalStateException("The registered client \""
                        + client.getClientId() + "\" has a secret, and the authorization "
                        + "server has nothing to check a secret with. Declare a "
                        + "PasswordEncoder bean -- the one the secret was encoded with -- or "
                        + "call clientSecretEncoder(...) on the authorizationServer() "
                        + "configurer.");
            }
        }
    }

    @Override
    public void configure(HttpSecurity http) {
        AuthorizationServerSettings s = settings();
        String issuer = s.getIssuer();
        String audience = s.getDefaultAudience();
        int verificationAttempts;
        int verificationWindow;
        try {
            // A source replaces the setting rather than backing it up: the API checks
            // tokens against the source alone, so one signed under the setting while the
            // source has no answer would be refused by the server that issued it.
            if (issuer == null && s.getIssuerSource() == null) {
                String configured = http.getConfig().get(AuthorizationServerSettings.ISSUER);
                issuer = configured == null ? null
                        : AuthorizationServerSettings.validIssuer(configured);
            }
            if (issuer == null && s.getIssuerSource() == null
                    && !http.getConfig().isDevelopmentProfile()) {
                throw new IllegalStateException("The authorization server needs to be told its "
                        + "issuer: set " + AuthorizationServerSettings.ISSUER + " to the address "
                        + "clients reach this server at, such as https://id.example.com");
            }
            if (audience == null) {
                audience = http.getConfig().get(AuthorizationServerSettings.AUDIENCE);
                if (audience != null && !com.codename1.backend.security.oauth2.server
                        .authorization.RegisteredClient.isResource(audience)) {
                    throw new IllegalStateException(AuthorizationServerSettings.AUDIENCE
                            + " must be an absolute address with no fragment: " + audience);
                }
            }
            if (clients == null) {
                clients = http.getSharedObject(RegisteredClientRepository.class);
            }
            if (clients == null) {
                throw new IllegalStateException("authorizationServer() needs to be told its "
                        + "clients: declare a RegisteredClientRepository bean");
            }
            if (authorizations == null) {
                authorizations = http.getSharedObject(OAuth2AuthorizationService.class);
            }
            if (authorizations == null) {
                System.err.println("cn1: the authorization server keeps its grants in this "
                        + "process: refresh tokens will not survive a restart and are not shared "
                        + "between processes. Declare an OAuth2AuthorizationService bean -- a "
                        + "JdbcOAuth2AuthorizationService over the DataSource -- to keep them in "
                        + "the database.");
                authorizations = new InMemoryOAuth2AuthorizationService();
            }
            if (keys == null) {
                keys = http.getSharedObject(JwkSource.class);
            }
            if (keys == null) {
                keys = AuthorizationServerKeys.load(http.getConfig());
            }
            if (encoder == null) {
                encoder = http.getSharedObject(JwtEncoder.class);
            }
            if (encoder == null) {
                encoder = new DefaultJwtEncoder(keys);
            }
            if (secrets == null) {
                secrets = http.uniqueSharedObject(PasswordEncoder.class,
                        "The authorization server", "authorizationServer().clientSecretEncoder(...)");
            }
            if (secrets == null) {
                requireNoSecrets(clients);
            }
            boolean configured = http.getConfig().get(DEVICE_VERIFICATION_ATTEMPTS, null) != null
                    || http.getConfig().get(DEVICE_VERIFICATION_WINDOW, null) != null;
            verificationAttempts = http.getConfig().getInt(DEVICE_VERIFICATION_ATTEMPTS, 10);
            verificationWindow = http.getConfig().getInt(DEVICE_VERIFICATION_WINDOW, 300);
            if (verificationAttempts < 1 || verificationWindow < 1) {
                throw new IllegalStateException(DEVICE_VERIFICATION_ATTEMPTS + " and "
                        + DEVICE_VERIFICATION_WINDOW + " must each be at least 1");
            }
            String counted = "the limiter given to deviceVerificationRateLimiter(...)";
            if (verificationLimiter == null) {
                RateLimiter bean = http.uniqueSharedObject(RateLimiter.class,
                        "The device verification page's limit on codes tried",
                        "authorizationServer().deviceVerificationRateLimiter(...)");
                RateLimiter derived = bean == null ? null : bean.derive("device-verification",
                        verificationAttempts, verificationWindow);
                if (derived != null) {
                    verificationLimiter = derived;
                    configured = false;
                } else {
                    verificationLimiter = bean;
                    counted = "the application's RateLimiter bean, which derives no limiter";
                }
            }
            if (verificationLimiter != null && configured) {
                throw new IllegalStateException(DEVICE_VERIFICATION_ATTEMPTS + " and "
                        + DEVICE_VERIFICATION_WINDOW + " would decide nothing: tries are "
                        + "counted by " + counted + ", by a limit of its own. Remove the "
                        + "settings, or give that limiter the numbers.");
            }
        } catch (IOException err) {
            throw new IllegalStateException("The authorization server could not be set up: "
                    + err.getMessage(), err);
        }
        OAuth2AuthorizationServer server = new OAuth2AuthorizationServer(s, issuer, audience,
                clients,
                authorizations, keys, encoder, secrets, customizer, userInfo, verificationLimiter,
                verificationAttempts, verificationWindow, clock);
        server.setIssuerRequired(!http.getConfig().isDevelopmentProfile());
        server.clientRegistration(registration);
        server.authorizationConsent(consent, consentPage);
        server.redirectUriValidator(redirectUriValidator);
        server.principalAttributes(principalAttributes);
        backChannel.target = server.backChannelLogout();
        server.endSessionHandler(new AllHandlers(http.logoutHooks().handlers, backChannel));
        http.addFilter(new OAuth2AuthorizationServerFilter(server),
                HttpSecurity.ORDER_AUTHORIZATION_SERVER);
        http.addFilter(new OAuth2AuthorizationEndpointFilter(server),
                HttpSecurity.ORDER_AUTHORIZATION_SERVER_USER);
    }
}
