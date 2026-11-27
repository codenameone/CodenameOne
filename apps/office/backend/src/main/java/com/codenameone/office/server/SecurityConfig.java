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
import com.codename1.backend.security.AntPathRequestMatcher;
import com.codename1.backend.security.HttpSecurity;
import com.codename1.backend.security.SecurityFilterChain;
import com.codename1.backend.security.SessionCreationPolicy;
import com.codename1.backend.security.core.userdetails.JdbcUserDetailsManager;
import com.codename1.backend.security.crypto.JwkSource;
import com.codename1.backend.security.crypto.PasswordEncoder;
import com.codename1.backend.security.oauth2.server.authorization.OAuth2AuthorizationService;
import com.codename1.backend.security.oauth2.server.authorization.RegisteredClientRepository;
import com.codename1.backend.security.ratelimit.InMemoryRateLimiter;
import com.codename1.backend.security.ratelimit.RateLimitKeys;

import java.io.IOException;

/// Who may call what.
///
/// The server is its own authorization server: the app signs a user in with an
/// e-mail address and a password through the authorization-code flow with PKCE
/// (`/login`, `/oauth2/authorize`, `/oauth2/token`, all the app-kit's) and gets
/// an access token. Everything under `/api` takes that token as a bearer token,
/// keeps no session, and answers for the caller's own account and documents.
/// Opening an account is the one `/api` call a stranger may make.
///
/// Signing in through an organization's own identity provider
/// (`office.oidc.issuer`, `office.oidc.client`) is reserved: the app-kit has no
/// client for an external OpenID Connect issuer yet, and this server does not
/// carry one of its own. Setting the property refuses to start rather than
/// quietly signing people in some other way; see [#api].
@Configuration
public class SecurityConfig {
    public static final String CLIENT_ID = "office-app";
    public static final String AUDIENCE = "urn:cn1office:api";
    public static final String OIDC_ISSUER_KEY = "office.oidc.issuer";

    @Bean
    public PasswordEncoder passwordEncoder() {
        return AccountSecurity.passwordEncoder();
    }

    @Bean
    public JdbcUserDetailsManager users(DataSource db) {
        return AccountSecurity.users(db);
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

    /// `/.well-known/cn1-office`, for anyone. It sits under the prefix the
    /// sign-in chain claims for the authorization server's own discovery
    /// documents, so it needs a chain of its own ahead of that one.
    @Bean
    @Order(0)
    public SecurityFilterChain discovery(HttpSecurity http) throws IOException {
        http.securityMatcher(WellKnown.PATH)
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }

    /// Signing in: ten tries a minute from one address unless
    /// `office.signin.per-minute` says otherwise (the test profile raises it).
    @Bean
    @Order(1)
    public SecurityFilterChain signIn(HttpSecurity http,
            @Value("${" + AccountSecurity.ISSUER_KEY + ":}") String issuer,
            @Value("${office.signin.per-minute:10}") int signInsPerMinute) throws IOException {
        return AccountSecurity.signIn(http, issuer, signInsPerMinute, AUDIENCE);
    }

    @Bean
    @Order(2)
    public SecurityFilterChain api(HttpSecurity http, JwkSource signingKeys,
            @Value("${" + AccountSecurity.ISSUER_KEY + ":}") String issuer,
            @Value("${" + OIDC_ISSUER_KEY + ":}") String oidcIssuer,
            JdbcUserDetailsManager users) throws IOException {
        // The hook for an external identity provider. When the app-kit grows an
        // OpenID Connect client, this is where its filter goes, ahead of the
        // bearer tokens below, and the accounts it signs in are created on first
        // sign-in. Until then a deployment that asks for it is told so.
        if (oidcIssuer.length() > 0) {
            throw new IllegalStateException(OIDC_ISSUER_KEY + " is set, but signing in through an "
                    + "external OpenID Connect issuer is not supported yet; unset it to use "
                    + "this server's own accounts");
        }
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
