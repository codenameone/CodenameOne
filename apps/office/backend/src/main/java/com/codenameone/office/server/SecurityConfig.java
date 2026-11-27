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
import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.Bean;
import com.codename1.backend.annotations.Configuration;
import com.codename1.backend.annotations.Order;
import com.codename1.backend.annotations.Value;
import com.codename1.backend.security.AntPathRequestMatcher;
import com.codename1.backend.security.HttpSecurity;
import com.codename1.backend.security.HttpStatusReturningLogoutSuccessHandler;
import com.codename1.backend.security.LogoutFilter;
import com.codename1.backend.security.SecurityFilter;
import com.codename1.backend.security.SecurityFilterChain;
import com.codename1.backend.security.SessionCreationPolicy;
import com.codename1.backend.security.core.userdetails.JdbcUserDetailsManager;
import com.codename1.backend.security.crypto.JwkSource;
import com.codename1.backend.security.crypto.PasswordEncoder;
import com.codename1.backend.security.oauth2.client.ClientRegistrations;
import com.codename1.backend.security.oauth2.client.FederatedIdentityRepository;
import com.codename1.backend.security.oauth2.client.JdbcFederatedIdentityRepository;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerSettings;
import com.codename1.backend.security.oauth2.server.authorization.OAuth2AuthorizationService;
import com.codename1.backend.security.oauth2.server.authorization.RegisteredClientRepository;
import com.codename1.backend.security.ratelimit.InMemoryRateLimiter;
import com.codename1.backend.security.ratelimit.RateLimitKeys;
import com.codename1.backend.security.saml2.RelyingPartyRegistrations;
import com.codenameone.office.server.account.FederatedAccounts;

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
    public RegisteredClientRepository clients(DataSource db,
            @Value("${" + AccountSecurity.ISSUER_KEY + ":}") String issuer) throws IOException {
        return AccountSecurity.clients(db, "cn1office", CLIENT_ID, "Codename One Office", issuer);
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
    public JwkSource signingKeys(Config config) throws IOException {
        return AccountSecurity.signingKeys(config);
    }

    /// `/.well-known/cn1-office` and `/register`, for anyone. The first sits
    /// under the prefix the sign-in chain claims for the authorization
    /// server's own discovery documents, so it needs a chain of its own ahead
    /// of that one.
    @Bean
    @Order(0)
    public SecurityFilterChain discovery(HttpSecurity http) throws IOException {
        http.securityMatcher(WellKnown.PATH, Pages.REGISTER)
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }

    /// Signing in: ten tries a minute from one address unless
    /// `office.signin.per-minute` says otherwise (the test profile raises it).
    ///
    /// This is [AccountSecurity#signIn] written out, because the kit's
    /// builds the chain itself and leaves no place to add a provider. Keep the
    /// two in step. What differs: the provider sign-ins, and the same-origin
    /// check lets through the one request that comes from another site by
    /// design -- a SAML identity provider posting its answer to
    /// [#SAML_SSO], which is held to the provider's signature instead.
    @Bean
    @Order(1)
    public SecurityFilterChain signIn(HttpSecurity http, Config config,
            @Value("${" + AccountSecurity.ISSUER_KEY + ":}") String issuer,
            @Value("${office.signin.per-minute:10}") int signInsPerMinute,
            @Value("${office.federation.trusted-email:}") String trustedEmail,
            FederatedAccounts federated, JdbcUserDetailsManager users) throws IOException {
        http.securityMatcher("/oauth2/**", "/.well-known/**", "/userinfo", "/login", "/login/**",
                        "/logout")
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                // No CSRF token, for the reasons AccountSecurity#signIn gives:
                // SameSite=Lax session cookies and the same-origin check stand in.
                .csrf(csrf -> csrf.disable())
                .addFilterBefore(sameOriginExceptSaml(issuer), LogoutFilter.class)
                .logout(logout -> logout
                        .logoutRequestMatcher(AntPathRequestMatcher.antMatcher("POST", "/logout"))
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(204)))
                .formLogin(form -> form
                        .successHandler((request, authentication) -> new HttpServer.Response(200,
                                "application/json", "{\"signedIn\":true}".getBytes("UTF-8"))
                                .header("Cache-Control", "no-store"))
                        .failureHandler((request, refused) -> new HttpServer.Response(401,
                                "application/json", "{\"signedIn\":false}".getBytes("UTF-8"))
                                .header("Cache-Control", "no-store")))
                .rateLimit("/login", RateLimitKeys.clientAddress(),
                        new InMemoryRateLimiter(signInsPerMinute, 60))
                .authorizationServer(server -> server
                        .settings(AuthorizationServerSettings.builder()
                                .defaultAudience(AUDIENCE).build()));
        FederatedSignIn providers = new FederatedSignIn(federated, users, trustedEmail);
        if (!ClientRegistrations.fromConfig(config).isEmpty()) {
            http.oauth2Login(oauth2 -> oauth2
                    .userService(providers.oauth2())
                    .oidcUserService(providers.oidc())
                    .failureHandler(FederatedSignIn.refusalPage()));
        }
        if (!RelyingPartyRegistrations.fromConfig(config).isEmpty()) {
            http.saml2Login(saml -> saml
                    .authenticationRequestBaseUri(SAML_AUTHENTICATE)
                    .loginProcessingBaseUri(SAML_SSO)
                    .metadataBaseUri(SAML_METADATA)
                    .authenticationConverter(providers.saml())
                    .failureHandler(FederatedSignIn.refusalPage()));
        }
        return http.build();
    }

    private static SecurityFilter sameOriginExceptSaml(String issuer) {
        final SecurityFilter sameOrigin = AccountSecurity.sameOrigin(issuer);
        return (request, chain) -> {
            // The target is the path with any query; the prefix test reads both alike.
            String path = request.getTarget();
            if (path != null && path.startsWith(SAML_SSO + "/")) {
                return chain.doFilter(request);
            }
            return sameOrigin.doFilter(request, chain);
        };
    }

    @Bean
    @Order(2)
    public SecurityFilterChain api(HttpSecurity http, JwkSource signingKeys,
            @Value("${" + AccountSecurity.ISSUER_KEY + ":}") String issuer,
            JdbcUserDetailsManager users) throws IOException {
        http.securityMatcher("/api/**")
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Opening accounts is the one thing here a stranger can ask for.
                .rateLimit("/api/account/register", RateLimitKeys.clientAddress(),
                        new InMemoryRateLimiter(20, 3600))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(AntPathRequestMatcher.antMatcher("POST",
                                "/api/account/register")).permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.decoder(
                        AccountSecurity.tokenDecoder(signingKeys, issuer, AUDIENCE))
                        .jwtAuthenticationConverter(AccountSecurity.accountRoles(users))));
        return http.build();
    }
}
