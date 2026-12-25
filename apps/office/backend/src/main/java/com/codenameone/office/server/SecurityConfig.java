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

import com.codename1.appkit.server.Grants;
import com.codename1.appkit.server.security.AccountSecurity;
import com.codename1.backend.Config;
import com.codename1.backend.DataSource;
import com.codename1.backend.annotations.Bean;
import com.codename1.backend.annotations.Configuration;
import com.codename1.backend.annotations.Order;
import com.codename1.backend.annotations.Value;
import com.codename1.backend.security.AnonymousAuthenticationFilter;
import com.codename1.backend.security.AntPathRequestMatcher;
import com.codename1.backend.security.HttpSecurity;
import com.codename1.backend.security.LogoutFilter;
import com.codename1.backend.security.SecurityFilterChain;
import com.codename1.backend.security.SessionCreationPolicy;
import com.codename1.backend.security.core.userdetails.JdbcUserDetailsManager;
import com.codename1.backend.security.crypto.JwkSource;
import com.codename1.backend.security.crypto.PasswordEncoder;
import com.codename1.backend.security.oauth2.client.ClientRegistrations;
import com.codename1.backend.security.oauth2.client.FederatedIdentityRepository;
import com.codename1.backend.security.oauth2.client.JdbcFederatedIdentityRepository;
import com.codename1.backend.security.oauth2.server.authorization.OAuth2AuthorizationService;
import com.codename1.backend.security.oauth2.server.authorization.RegisteredClientRepository;
import com.codename1.backend.security.ratelimit.InMemoryRateLimiter;
import com.codename1.backend.security.ratelimit.RateLimitKeys;
import com.codename1.backend.security.saml2.RelyingPartyRegistrations;
import com.codenameone.office.server.account.FederatedAccounts;
import com.codenameone.office.server.apikeys.ApiKeyClock;
import com.codenameone.office.server.apikeys.ApiKeyFilter;
import com.codenameone.office.server.apikeys.ApiKeys;
import com.codenameone.office.server.scim.ScimEndpoint;

import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerKeys;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerSettings;
import com.codename1.backend.security.crypto.Jwk;
import com.codenameone.office.server.settings.ServerSettings;
import java.io.IOException;

/// Who may call what.
///
/// The server is its own authorization server: the app signs a user in through
/// the authorization-code flow with PKCE (`/login`, `/oauth2/authorize`,
/// `/oauth2/token`, all the app-kit's) and gets an access token. Everything
/// under `/api` takes that token as a bearer token, keeps no session, and
/// answers for the caller's own account and documents. Opening an account is
/// the one `/api` call a stranger may make, and the [Pages] the one page.
///
/// Signing in may also go through an organization's identity provider: any
/// `cn1.security.oauth2.client.registration.<id>.*` setting turns on OpenID
/// Connect / OAuth 2 sign-in, any
/// `cn1.security.saml2.relyingparty.registration.<id>.*` setting SAML, and
/// `/login` then offers a link per provider. Either ends in the same session a
/// password does, as the local account [FederatedAccounts] says it is, so
/// `/oauth2/authorize` goes on to issue this server's own tokens.
@Configuration
public class SecurityConfig {
    public static final String CLIENT_ID = "office-app";
    public static final String AUDIENCE = "urn:cn1office:api";
    /// Where SAML sign-ins start, answer and publish this server's metadata:
    /// under `/login`, the prefix the sign-in chain already claims.
    public static final String SAML_AUTHENTICATE = "/login/saml2/authenticate";
    public static final String SAML_SSO = "/login/saml2/sso";
    public static final String SAML_METADATA = "/login/saml2/metadata";
    /// The OpenAPI document the build writes from the endpoint declarations
    /// (`cn1.openapi.path`), and its docs page (`cn1.openapi.ui.path`); public.
    public static final String OPENAPI = "/api/openapi.json";
    public static final String API_DOCS = "/api/docs";

    @Bean
    public PasswordEncoder passwordEncoder() {
        return AccountSecurity.passwordEncoder();
    }

    @Bean
    public JdbcUserDetailsManager users(DataSource db) {
        return AccountSecurity.users(db);
    }

    /// The links between a provider's users and the accounts here, in the
    /// runtime's `cn1_federated_identity` table.
    @Bean
    public FederatedIdentityRepository identities(DataSource db) {
        return new JdbcFederatedIdentityRepository(db);
    }

    @Bean
    public RegisteredClientRepository clients(DataSource db, Config config,
            @Value("${" + AccountSecurity.ISSUER_KEY + ":}") String issuer,
            @Value("${cn1.server.port:8080}") int port,
            @Value("${cn1.webapp.path:/}") String webApp,
            ServerSettings settings) throws IOException {
        // read per request from the source the signing chain uses, so the web
        // redirect follows a stored "Public address" without a restart
        return AccountSecurity.clients(db, "cn1office", CLIENT_ID, "Quantum Office",
                issuerSource(settings, issuer, config, port),
                AccountSecurity.WEB_REDIRECT_PATH, webAppRedirect(webApp));
    }

    /// The page beside the app's web build that answers a sign-in the app opened in a
    /// popup (the organization sign-in): the JavaScript port's `oauth-redirect.html`,
    /// under wherever `cn1.webapp.path` mounts the build.
    static String webAppRedirect(String webApp) {
        String path = webApp == null ? "" : webApp.trim();
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        if (path.length() > 0 && path.charAt(0) != '/') {
            path = "/" + path;
        }
        return path + "/oauth-redirect.html";
    }

    @Bean
    public OAuth2AuthorizationService authorizations(DataSource db) {
        return AccountSecurity.authorizations(db);
    }

    /// The sign-ins an account has open. The kit declares no beans of its own.
    @Bean
    public Grants grants(DataSource db, OAuth2AuthorizationService authorizations) {
        return new Grants(db, authorizations);
    }

    @Bean
    public JwkSource signingKeys(Config config, ServerSettings settings) throws IOException {
        String listed = config.get(AuthorizationServerKeys.KEYS, "");
        if ((listed == null || listed.trim().isEmpty()) && !config.isDevelopmentProfile()) {
            // No key file configured: sign with a key generated once and kept in the
            // database, so a private server needs no configuration and its tokens keep
            // verifying across restarts.
            return AuthorizationServerKeys.of(java.util.Collections.singletonList(AuthorizationServerKeys.usable(
                    Jwk.ofPrivateKey(settings.rsaKey(ServerSettings.SIGNING_KEY)), "the stored key")));
        }
        return AccountSecurity.signingKeys(config);
    }

    /// `/.well-known/cn1-office` and `/register`, for anyone. The first sits
    /// under the prefix the sign-in chain claims for the authorization
    /// server's own discovery documents, so it needs a chain of its own ahead
    /// of that one.
    @Bean
    @Order(0)
    public SecurityFilterChain discovery(HttpSecurity http) throws IOException {
        http.securityMatcher(WellKnown.PATH, Pages.REGISTER, OPENAPI, API_DOCS,
                // the end of a sign-in from the app in a browser (SignInCodePage)
                AccountSecurity.WEB_REDIRECT_PATH,
                com.codenameone.office.server.workflow.LtiJwksEndpoint.PATH,
                com.codenameone.office.server.workflow.LtiFileEndpoint.PREFIX + "**",
                // a public link: one segment, the token, and nothing below it
                com.codenameone.office.server.documents.LinkEndpoint.PREFIX + "*")
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }

    /// Signing in: the kit's chain ([AccountSecurity#signInChain]), ten tries
    /// a minute from one address unless `office.signin.per-minute` says
    /// otherwise (the test profile raises it), with the providers added.
    ///
    /// The kit already lets through the one request that comes from another
    /// site by design -- a SAML identity provider posting its answer to
    /// [#SAML_SSO] -- and answers a browser at the sign-in page with
    /// redirects. What this server adds: the provider sign-ins, linking one to
    /// an existing password account ([FederatedSignIn#refusalPage]), and
    /// bringing a SAML sign-in back to the app's authorization request
    /// ([SamlReturn]).
    @Bean
    @Order(1)
    public SecurityFilterChain signIn(HttpSecurity http, Config config,
            @Value("${" + AccountSecurity.ISSUER_KEY + ":}") String issuer,
            @Value("${cn1.server.port:8080}") int port,
            @Value("${office.signin.per-minute:10}") int signInsPerMinute,
            @Value("${office.federation.trusted-email:}") String trustedEmail,
            @Value("${office.oidc.groups-claim:groups}") String groupsClaim,
            FederatedAccounts federated, JdbcUserDetailsManager users,
            ServerSettings settings, com.codenameone.office.server.scim.GroupDirectory directory)
            throws IOException {
        final FederatedSignIn providers = new FederatedSignIn(federated, users, trustedEmail);
        providers.syncGroupsFrom(directory, groupsClaim);
        // The issuer has a first-run default; see tokenIssuer.
        AccountSecurity.signInChain(http, issuerSource(settings, issuer, config, port),
                signInsPerMinute, AUDIENCE)
                .formLogin(form -> form.successHandler(providers::passwordSignedIn));
        if (!ClientRegistrations.fromConfig(config).isEmpty()) {
            http.oauth2Login(oauth2 -> oauth2
                    .userService(providers.oauth2())
                    .oidcUserService(providers.oidc())
                    .failureHandler(providers.refusalPage()));
        }
        if (!RelyingPartyRegistrations.fromConfig(config).isEmpty()) {
            http.addFilterBefore(SamlReturn.remember(SAML_AUTHENTICATE), LogoutFilter.class)
                    .saml2Login(saml -> saml
                    .authenticationRequestBaseUri(SAML_AUTHENTICATE)
                    .loginProcessingBaseUri(SAML_SSO)
                    .metadataBaseUri(SAML_METADATA)
                    .authenticationConverter(providers.saml())
                    .successHandler(SamlReturn::resume)
                    .failureHandler(providers.refusalPage()));
        }
        return http.build();
    }

    /// SCIM provisioning: no session and no sign-in; [ScimEndpoint] checks its own
    /// bearer token on every request.
    @Bean
    @Order(4)
    public SecurityFilterChain scim(HttpSecurity http) throws IOException {
        http.securityMatcher(ScimEndpoint.ROOT + "/**")
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }

    /// Requests that present an API key (`X-API-Key`, or a `cn1o_` bearer value):
    /// a chain without the token decoder, where [ApiKeyFilter] signs the key in,
    /// enforces its scopes and limits its rate (a token bucket per key).
    @Bean
    @Order(2)
    public SecurityFilterChain apiKeyChain(HttpSecurity http, ApiKeys keys, ApiKeyClock clock,
            @Value("${office.apikey.per-minute:120}") int perMinute) throws IOException {
        InMemoryRateLimiter limiter = new InMemoryRateLimiter(perMinute, 60);
        limiter.setClock(clock);
        http.securityMatcher(request -> ApiKeyFilter.presents(request)
                        && request.getTarget().startsWith("/api/"))
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new ApiKeyFilter(keys, limiter),
                        AnonymousAuthenticationFilter.class)
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated());
        return http.build();
    }

    /// The issuer tokens are signed and checked with. A PRIVATE SERVER STARTED
    /// WITH NO CONFIGURATION AT ALL has to boot, and the authorization server
    /// refuses to start without an issuer outside the development profile, so a
    /// jar run from an empty directory died before its first request. With none
    /// configured the issuer is this machine on the port it listens on, the
    /// address a first run is reached at; a server reached from elsewhere sets
    /// the issuer. The signing chain and the API's decoder must agree on it.
    static String tokenIssuer(String configured, Config config, int port) {
        if (configured != null && configured.length() > 0 || config.isDevelopmentProfile()) {
            return configured;
        }
        return "http://localhost:" + port;
    }

    /// The issuer read on every request: the configured property, else the
    /// "Public address" an administrator stored in the server settings, else
    /// [#tokenIssuer]. A change to the stored value takes effect on the next
    /// request for the tokens signed and the tokens accepted alike, so every
    /// token issued under the old address stops validating and everyone signs in
    /// again; the change itself is audited by [ServerSettings#set].
    static AuthorizationServerSettings.IssuerSource issuerSource(final ServerSettings settings,
            String configured, Config config, int port) {
        return storedIssuer(settings, tokenIssuer(configured, config, port));
    }

    /// The stored "Public address" read on every call, else `fallback`.
    /// [#issuerSource] and the discovery document ([WellKnown]) both read it
    /// here; discovery falls back to the configured property alone, so a
    /// server with neither answers relative paths the app resolves against the
    /// host it asked, rather than a loopback address a phone cannot reach.
    static AuthorizationServerSettings.IssuerSource storedIssuer(final ServerSettings settings,
            String fallbackIssuer) {
        final String fallback = fallbackIssuer == null ? "" : fallbackIssuer;
        return () -> {
            try {
                return settings.get(AccountSecurity.ISSUER_KEY, fallback);
            } catch (IOException e) {
                return fallback;
            }
        };
    }

    /// The support desk ([com.codenameone.office.server.support.SupportDesk]): the same tokens
    /// as the API, read but not required, because the desk decides for itself. A signed-in
    /// account chats as itself and an administrator answers from the inbox; a request with no
    /// token is a visitor the desk asks to sign in, and a bad token is refused here as
    /// anywhere else. Its writes are rate limited by the desk.
    @Bean
    @Order(5)
    public SecurityFilterChain support(HttpSecurity http, JwkSource signingKeys, Config config,
            @Value("${cn1.server.port:8080}") int port,
            @Value("${" + AccountSecurity.ISSUER_KEY + ":}") String issuer,
            JdbcUserDetailsManager users, ServerSettings settings) throws IOException {
        http.securityMatcher(com.codenameone.office.server.support.SupportDesk.PREFIX + "/**")
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.decoder(
                        AccountSecurity.tokenDecoder(signingKeys,
                                issuerSource(settings, issuer, config, port), AUDIENCE))
                        .jwtAuthenticationConverter(AccountSecurity.accountRoles(users))));
        return http.build();
    }

    @Bean
    @Order(3)
    public SecurityFilterChain api(HttpSecurity http, JwkSource signingKeys, Config config,
            @Value("${cn1.server.port:8080}") int port,
            @Value("${" + AccountSecurity.ISSUER_KEY + ":}") String issuer,
            JdbcUserDetailsManager users, ServerSettings settings) throws IOException {
        http.securityMatcher("/api/**")
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Opening accounts is the one thing here a stranger can ask for.
                .rateLimit("/api/account/register", RateLimitKeys.clientAddress(),
                        new InMemoryRateLimiter(20, 3600))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(AntPathRequestMatcher.antMatcher("POST",
                                "/api/account/register")).permitAll()
                        // the billing hook checks its own HMAC signature (BillingEndpoint)
                        .requestMatchers(AntPathRequestMatcher.antMatcher("POST",
                                com.codenameone.office.server.quota.BillingEndpoint.PATH)).permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.decoder(
                        AccountSecurity.tokenDecoder(signingKeys,
                                issuerSource(settings, issuer, config, port), AUDIENCE))
                        .jwtAuthenticationConverter(AccountSecurity.accountRoles(users))));
        return http.build();
    }
}
