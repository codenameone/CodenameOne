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

import com.codename1.backend.HttpServer;
import com.codename1.backend.security.oauth2.client.ClientRegistration;
import com.codename1.backend.security.oauth2.client.ClientRegistrationRepository;
import com.codename1.backend.security.oauth2.client.OAuth2AuthenticationToken;
import com.codename1.backend.security.oauth2.client.OidcUser;
import com.codename1.backend.security.oauth2.core.OAuth2Parameters;

/// After a local sign-out, sends a user who signed in with OpenID Connect to
/// the provider's end-session endpoint (OpenID Connect RP-Initiated Logout),
/// with the ID token as `id_token_hint`, so the provider's session ends too.
/// A user who signed in any other way, or whose provider has no such
/// endpoint, goes where `next` sends them.
///
/// ```java
/// http.oidcLogout(o -> o.clientInitiated("{baseUrl}/"));
/// ```
public final class OidcClientInitiatedLogoutSuccessHandler implements LogoutSuccessHandler {
    private final ClientRegistrationRepository registrations;
    private final LogoutSuccessHandler next;
    private String postLogoutRedirectUri;

    /// @param next what answers when the provider is not asked
    public OidcClientInitiatedLogoutSuccessHandler(ClientRegistrationRepository registrations,
                                                   LogoutSuccessHandler next) {
        this.registrations = registrations;
        this.next = next;
    }

    /// Where the provider sends the user back to, which must be registered
    /// with it; `{baseUrl}` stands for this server's scheme and host. Unset,
    /// none is sent and the provider shows its own page.
    public void setPostLogoutRedirectUri(String postLogoutRedirectUri) {
        this.postLogoutRedirectUri = postLogoutRedirectUri;
    }

    @Override
    public HttpServer.Response onLogoutSuccess(HttpServer.Request request, Authentication authentication)
            throws Exception {
        if (authentication instanceof OAuth2AuthenticationToken
                && ((OAuth2AuthenticationToken) authentication).getPrincipal() instanceof OidcUser) {
            OAuth2AuthenticationToken token = (OAuth2AuthenticationToken) authentication;
            ClientRegistration registration = registrations.findByRegistrationId(
                    token.getAuthorizedClientRegistrationId());
            String endSession = registration == null ? null
                    : registration.getProviderDetails().getEndSessionUri();
            if (endSession != null) {
                StringBuilder target = new StringBuilder(endSession)
                        .append(endSession.indexOf('?') < 0 ? '?' : '&')
                        .append("id_token_hint=").append(OAuth2Parameters.encode(
                                ((OidcUser) token.getPrincipal()).getIdToken().getTokenValue()))
                        .append("&client_id=").append(OAuth2Parameters.encode(registration.getClientId()));
                String back = postLogoutRedirectUri(request);
                if (back != null) {
                    target.append("&post_logout_redirect_uri=").append(OAuth2Parameters.encode(back));
                }
                return Responses.redirect(target.toString());
            }
        }
        return next.onLogoutSuccess(request, authentication);
    }

    private String postLogoutRedirectUri(HttpServer.Request request) {
        if (postLogoutRedirectUri == null || postLogoutRedirectUri.indexOf("{baseUrl}") < 0) {
            return postLogoutRedirectUri;
        }
        String host = request.getHeader("Host");
        if (host == null) {
            return null;
        }
        String base = (request.isSecure() ? "https://" : "http://") + host;
        int at = postLogoutRedirectUri.indexOf("{baseUrl}");
        return postLogoutRedirectUri.substring(0, at) + base + postLogoutRedirectUri.substring(at + 9);
    }
}
