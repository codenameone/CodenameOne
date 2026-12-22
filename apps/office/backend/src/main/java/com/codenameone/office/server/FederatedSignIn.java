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
import com.codename1.backend.HttpServer;
import com.codename1.backend.HttpSession;
import com.codename1.backend.security.Authentication;
import com.codename1.backend.security.AuthenticationFailureHandler;
import com.codename1.backend.security.GrantedAuthority;
import com.codename1.backend.security.core.userdetails.JdbcUserDetailsManager;
import com.codename1.backend.security.oauth2.client.DefaultOAuth2User;
import com.codename1.backend.security.oauth2.client.DefaultOAuth2UserService;
import com.codename1.backend.security.oauth2.client.DefaultOidcUser;
import com.codename1.backend.security.oauth2.client.OAuth2User;
import com.codename1.backend.security.oauth2.client.OAuth2UserRequest;
import com.codename1.backend.security.oauth2.client.OAuth2UserService;
import com.codename1.backend.security.oauth2.client.OidcUser;
import com.codename1.backend.security.oauth2.client.OidcUserRequest;
import com.codename1.backend.security.oauth2.client.OidcUserService;
import com.codename1.backend.security.oauth2.core.OAuth2AuthenticationException;
import com.codename1.backend.security.oauth2.core.OAuth2Error;
import com.codename1.backend.security.saml2.Saml2AuthenticatedPrincipal;
import com.codename1.backend.security.saml2.Saml2Authentication;
import com.codename1.backend.security.saml2.Saml2AuthenticationConverter;
import com.codename1.backend.security.saml2.Saml2AuthenticationException;
import com.codenameone.office.server.account.FederatedAccounts;
import com.codenameone.office.server.account.FederatedRefusal;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Ties the runtime's OAuth 2 / OpenID Connect and SAML sign-ins to
/// [FederatedAccounts], so that whoever a provider signs in ends up in an
/// ordinary session of a local account -- the one `/oauth2/authorize` then
/// issues this server's own tokens for.
///
/// Whether an address is one the provider vouches for: OpenID Connect's
/// `email_verified`, or Microsoft Entra ID's optional `xms_edov` claim. A
/// registration named in `office.federation.trusted-email` is taken at its
/// word without either -- right for a corporate directory that is the
/// authority for its own domains, wrong for a public provider. A SAML
/// assertion is always taken at its word: the operator configured the
/// identity provider and its signing certificate by hand.
final class FederatedSignIn {
    private static final String NAMEID_TRANSIENT =
            "urn:oasis:names:tc:SAML:2.0:nameid-format:transient";
    private static final String NAMEID_EMAIL =
            "urn:oasis:names:tc:SAML:1.1:nameid-format:emailAddress";
    private static final String[] SAML_EMAIL = {"email", "mail", "Email", "emailaddress",
        "http://schemas.xmlsoap.org/ws/2005/05/identity/claims/emailaddress",
        "urn:oid:0.9.2342.19200300.100.1.3"};

    private final FederatedAccounts accounts;
    private final JdbcUserDetailsManager users;
    private final Set<String> trustedEmail = new HashSet<String>();
    private final OidcUserService oidcDelegate = new OidcUserService();
    private final DefaultOAuth2UserService oauth2Delegate = new DefaultOAuth2UserService();

    private com.codenameone.office.server.scim.GroupDirectory directory;
    private String groupsClaim = "";

    FederatedSignIn(FederatedAccounts accounts, JdbcUserDetailsManager users,
            String trustedEmailRegistrations) {
        this.accounts = accounts;
        this.users = users;
        for (String id : Split.on(trustedEmailRegistrations, ',')) {
            String trimmed = id.trim();
            if (trimmed.length() > 0) {
                trustedEmail.add(trimmed);
            }
        }
    }

    /// Makes every OIDC or OAuth 2 sign-in bring the account's group memberships
    /// in line with the claim `claim` (`office.oidc.groups-claim`, `groups` by
    /// default; empty turns it off).
    void syncGroupsFrom(com.codenameone.office.server.scim.GroupDirectory groups, String claim) {
        this.directory = groups;
        this.groupsClaim = claim == null ? "" : claim.trim();
    }

    /// Applies the groups a sign-in's claims name to `username` through
    /// [com.codenameone.office.server.scim.GroupDirectory#applyClaims]. A
    /// provider that sends no such claim at all leaves the memberships alone --
    /// most providers only send it when configured to, and its absence is not
    /// "in no group". The claim may be a list or one space- or comma-separated
    /// string.
    static void syncGroups(com.codenameone.office.server.scim.GroupDirectory groups, String claim,
            String username, Map<String, Object> claims) {
        if (groups == null || claim == null || claim.length() == 0 || claims == null
                || !claims.containsKey(claim)) {
            return;
        }
        try {
            groups.applyClaims(username, claimedGroups(claims.get(claim)));
        } catch (IOException err) {
            throw new OAuth2AuthenticationException(new OAuth2Error("server_error"),
                    "The group memberships could not be updated", err);
        }
    }

    /// The group names a claim value carries.
    static List<String> claimedGroups(Object value) {
        List<String> out = new ArrayList<String>();
        if (value instanceof java.util.Collection) {
            for (Object o : (java.util.Collection<?>) value) {
                if (o != null && o.toString().trim().length() > 0) {
                    out.add(o.toString().trim());
                }
            }
        } else if (value instanceof Object[]) {
            for (Object o : (Object[]) value) {
                if (o != null && o.toString().trim().length() > 0) {
                    out.add(o.toString().trim());
                }
            }
        } else if (value instanceof String) {
            String s = (String) value;
            int start = 0;
            for (int i = 0; i <= s.length(); i++) {
                if (i == s.length() || s.charAt(i) == ',' || s.charAt(i) == ' ') {
                    if (i > start) {
                        out.add(s.substring(start, i));
                    }
                    start = i + 1;
                }
            }
        }
        return out;
    }

    private List<GrantedAuthority> authorities(String username) {
        return new ArrayList<GrantedAuthority>(users.loadUserByUsername(username)
                .getAuthorities());
    }

    static boolean isTrue(Object value) {
        return Boolean.TRUE.equals(value) || "true".equals(value);
    }

    private boolean vouched(String registrationId, Map<String, Object> claims) {
        return trustedEmail.contains(registrationId) || isTrue(claims.get("email_verified"))
                || isTrue(claims.get("xms_edov"));
    }

    private static String text(Object value) {
        return value instanceof String ? (String) value : null;
    }

    private String local(String registrationId, String subject, Map<String, Object> claims) {
        try {
            return accounts.localAccount(registrationId, subject, text(claims.get("email")),
                    vouched(registrationId, claims));
        } catch (FederatedRefusal refused) {
            throw new OAuth2AuthenticationException(new OAuth2Error(refused.code(),
                    refused.getMessage(), null), refused.getMessage(), refused);
        } catch (IOException err) {
            throw new OAuth2AuthenticationException(new OAuth2Error("server_error"),
                    "The account could not be read", err);
        }
    }

    /// For a provider without OpenID Connect.
    OAuth2UserService<OAuth2UserRequest, OAuth2User> oauth2() {
        return request -> {
            OAuth2User remote = oauth2Delegate.loadUser(request);
            String username = local(request.getClientRegistration().getRegistrationId(),
                    remote.getName(), remote.getAttributes());
            syncGroups(directory, groupsClaim, username, remote.getAttributes());
            return new DefaultOAuth2User(username, authorities(username), remote.getAttributes());
        };
    }

    /// For an OpenID Connect provider.
    OAuth2UserService<OidcUserRequest, OidcUser> oidc() {
        return request -> {
            OidcUser remote = oidcDelegate.loadUser(request);
            String username = local(request.getClientRegistration().getRegistrationId(),
                    remote.getSubject(), remote.getClaims());
            syncGroups(directory, groupsClaim, username, remote.getClaims());
            return new DefaultOidcUser(username, authorities(username), remote.getIdToken(),
                    remote.getClaims());
        };
    }

    /// For SAML: the principal is renamed after the local account, which is
    /// the name the session, the tokens and the API then see.
    Saml2AuthenticationConverter saml() {
        return principal -> {
            if (NAMEID_TRANSIENT.equals(principal.getNameIdFormat())) {
                throw new Saml2AuthenticationException(FederatedAccounts.EMAIL_NOT_VERIFIED,
                        "The identity provider sends a different NameID every time; configure "
                        + "it to send a persistent one or the e-mail address.");
            }
            String email = null;
            for (String name : SAML_EMAIL) {
                email = principal.getFirstAttribute(name);
                if (email != null) {
                    break;
                }
            }
            if (email == null && NAMEID_EMAIL.equals(principal.getNameIdFormat())) {
                email = principal.getName();
            }
            String username;
            try {
                username = accounts.localAccount(principal.getRelyingPartyRegistrationId(),
                        principal.getName(), email, true);
            } catch (FederatedRefusal refused) {
                throw new Saml2AuthenticationException(refused.code(), refused.getMessage(),
                        refused);
            } catch (IOException err) {
                throw new Saml2AuthenticationException("server_error",
                        "The account could not be read", err);
            }
            Saml2AuthenticatedPrincipal renamed = new Saml2AuthenticatedPrincipal(username,
                    principal.getNameIdFormat(), principal.getAttributes(),
                    principal.getSessionIndexes(), principal.getRelyingPartyRegistrationId(),
                    principal.getNameQualifier(), principal.getSpNameQualifier());
            return new Saml2Authentication(renamed, authorities(username));
        };
    }

    /// Where the refused sign-in waiting to be linked is kept, in the session
    /// the refusal page opened: the registration, the provider's user and the
    /// account, one per line. Kept on the server, so the form that completes
    /// it names nothing but the account's password.
    static final String PENDING_LINK = "office.pending-link";
    /// The field the refusal page's form sends along with the password.
    static final String LINK_FIELD = "link";

    /// The page a refused sign-in ends on. Only this server's own refusals
    /// say why; anything else the provider or the runtime refused is
    /// answered with a general line, as the runtime's own page does.
    ///
    /// A refusal because the address already has a password account offers
    /// to link the two: the password, posted to `/login` like the sign-in
    /// page's own form, proves the account is the person's, and
    /// [#passwordSignedIn] then ties the provider's user to it.
    AuthenticationFailureHandler refusalPage() {
        return (request, refused) -> {
            String message = null;
            if (refused instanceof OAuth2AuthenticationException) {
                OAuth2Error error = ((OAuth2AuthenticationException) refused).getError();
                if (error != null && error.getErrorCode() != null
                        && error.getErrorCode().startsWith("office_")) {
                    message = error.getDescription();
                }
            } else if (refused instanceof Saml2AuthenticationException) {
                String code = ((Saml2AuthenticationException) refused).getErrorCode();
                if (code != null && code.startsWith("office_")) {
                    message = refused.getMessage();
                }
            }
            if (message == null) {
                message = "The sign-in did not complete. Try again, or ask your administrator.";
            }
            FederatedRefusal linkable = linkable(refused);
            StringBuilder body = new StringBuilder(1024);
            body.append("<p role=\"alert\">").append(Pages.escape(message)).append("</p>\n");
            if (linkable != null) {
                request.getSession(true).setAttribute(PENDING_LINK, linkable.registrationId()
                        + "\n" + linkable.subject() + "\n" + linkable.address());
                String address = Pages.escape(linkable.address());
                body.append("<form method=\"post\" action=\"/login\">\n");
                body.append("<input type=\"hidden\" name=\"username\" value=\"").append(address)
                        .append("\">\n");
                body.append("<input type=\"hidden\" name=\"" + LINK_FIELD + "\" value=\"1\">\n");
                body.append("<p><label for=\"password\">Password for ").append(address)
                        .append("</label>\n");
                body.append("<input type=\"password\" id=\"password\" name=\"password\" required "
                        + "autofocus autocomplete=\"current-password\"></p>\n"
                        + "<button type=\"submit\">Link and sign in</button>\n</form>\n");
            }
            body.append("<p><a href=\"/login\">Back to sign in</a></p>\n");
            return Pages.page(403, "Cannot sign you in", body.toString());
        };
    }

    /// The refusal a password can turn into a link, found among the causes.
    private static FederatedRefusal linkable(Throwable refused) {
        for (Throwable t = refused; t != null; t = t.getCause()) {
            if (t instanceof FederatedRefusal) {
                FederatedRefusal r = (FederatedRefusal) t;
                return FederatedAccounts.ACCOUNT_EXISTS.equals(r.code())
                        && r.registrationId() != null ? r : null;
            }
        }
        return null;
    }

    /// The sign-in form accepted a password. When it was the refusal page's
    /// form and the account is the one the waiting sign-in named, the
    /// provider's user is linked to it. Then the browser goes back to what it
    /// was signing in for -- after a SAML sign-in that is the
    /// [SamlReturn] cookie -- and the app gets its status, as from the kit.
    HttpServer.Response passwordSignedIn(HttpServer.Request request,
            Authentication authentication) throws IOException {
        HttpSession session = request.getSession(false);
        Object pending = session == null ? null : session.getAttribute(PENDING_LINK);
        if (pending instanceof String) {
            session.removeAttribute(PENDING_LINK);
            List<String> parts = Split.on((String) pending, '\n');
            if (parts.size() == 3 && request.param(LINK_FIELD) != null
                    && parts.get(2).equals(authentication.getName())) {
                accounts.link(parts.get(0), parts.get(1), parts.get(2));
            }
        }
        if (AccountSecurity.fromPage(request) && SamlReturn.read(request) != null) {
            return SamlReturn.resume(request, authentication);
        }
        return AccountSecurity.passwordSignedIn(request, authentication);
    }
}
