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

import com.codename1.backend.security.oauth2.client.ClientRegistrationRepository;

/// OpenID Connect logout for a server that signs users in with
/// [OAuth2LoginConfigurer]: back-channel logout from the provider, and
/// sending a user who signs out here to sign out at the provider too.
///
/// ```java
/// http.oauth2Login(Customizer.withDefaults())
///     .oidcLogout(o -> o.backChannel(Customizer.withDefaults()).clientInitiated("{baseUrl}/"));
/// ```
///
/// Register `<baseUrl>/logout/connect/back-channel/<registrationId>` as the
/// client's back-channel logout URI at the provider.
public final class OidcLogoutConfigurer extends SecurityConfigurer {
    private BackChannelLogoutConfigurer backChannel;
    private boolean clientInitiated;
    private String postLogoutRedirectUri;

    OidcLogoutConfigurer() {
    }

    /// Accepts logout tokens from the providers users sign in with.
    public OidcLogoutConfigurer backChannel(Customizer<BackChannelLogoutConfigurer> customizer) {
        if (backChannel == null) {
            backChannel = new BackChannelLogoutConfigurer();
        }
        customizer.customize(backChannel);
        return this;
    }

    /// Sends a user who signed in with OpenID Connect to the provider's
    /// end-session endpoint after signing out here; see
    /// [OidcClientInitiatedLogoutSuccessHandler#setPostLogoutRedirectUri].
    ///
    /// @param postLogoutRedirectUri where the provider sends them back, or null
    public OidcLogoutConfigurer clientInitiated(String postLogoutRedirectUri) {
        this.clientInitiated = true;
        this.postLogoutRedirectUri = postLogoutRedirectUri;
        return this;
    }

    @Override
    public void init(HttpSecurity http) {
        if (backChannel != null) {
            http.addSignInListener(new OidcBackChannelLogoutFilter.SignIns(Clock.SYSTEM));
        }
    }

    @Override
    public void configure(HttpSecurity http) {
        OAuth2LoginConfigurer login = http.getConfigurer(OAuth2LoginConfigurer.class);
        if (login == null) {
            throw new IllegalStateException("oidcLogout(...) needs oauth2Login(...)");
        }
        ClientRegistrationRepository registrations = login.registrations(http);
        if (backChannel != null) {
            http.addFilter(new OidcBackChannelLogoutFilter(registrations, backChannel.logoutUri, Clock.SYSTEM),
                    HttpSecurity.ORDER_OIDC_LOGOUT);
        }
        if (clientInitiated) {
            // Wrapped when the first logout succeeds, so the handler the
            // logout configurer settles on is the one it falls back to.
            http.logoutHooks().wrappers.add(new ProviderLogout(registrations, postLogoutRedirectUri));
        }
    }

    private static final class ProviderLogout implements LogoutHooks.Wrapper {
        private final ClientRegistrationRepository registrations;
        private final String back;

        ProviderLogout(ClientRegistrationRepository registrations, String back) {
            this.registrations = registrations;
            this.back = back;
        }

        @Override
        public LogoutSuccessHandler wrap(LogoutSuccessHandler next) {
            OidcClientInitiatedLogoutSuccessHandler handler =
                    new OidcClientInitiatedLogoutSuccessHandler(registrations, next);
            handler.setPostLogoutRedirectUri(back);
            return handler;
        }
    }

    /// Where the provider posts logout tokens.
    public static final class BackChannelLogoutConfigurer {
        private String logoutUri = "/logout/connect/back-channel/";

        BackChannelLogoutConfigurer() {
        }

        /// The path the registration id is appended to;
        /// `/logout/connect/back-channel/` unless set.
        public BackChannelLogoutConfigurer logoutUri(String logoutUri) {
            if (logoutUri == null || !logoutUri.startsWith("/") || !logoutUri.endsWith("/")) {
                throw new IllegalArgumentException("A path that starts and ends with /");
            }
            this.logoutUri = logoutUri;
            return this;
        }
    }
}
