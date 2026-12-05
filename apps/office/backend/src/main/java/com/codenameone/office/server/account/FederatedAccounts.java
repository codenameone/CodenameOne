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
package com.codenameone.office.server.account;

import com.codenameone.office.server.settings.ServerSettings;

import com.codename1.backend.annotations.Component;
import com.codename1.backend.security.oauth2.client.FederatedIdentityRepository;

import java.io.IOException;

/// Which local account somebody an identity provider signed in is.
///
/// The link -- the registration's id and the provider's subject for the user
/// -- is the only thing that names an account. An address is consulted once,
/// on the first sign-in, to open a new account; it never ties a provider's user
/// to an account that already exists, because that would let whoever controls
/// a provider's idea of an address take over the account of that name. A
/// first sign-in whose address already has an account here is refused, with
/// the reason.
@Component
public class FederatedAccounts {
    /// The account the link names is gone.
    public static final String ACCOUNT_UNAVAILABLE = "office_account_unavailable";
    /// The provider gave no address, or none it vouches for.
    public static final String EMAIL_NOT_VERIFIED = "office_email_not_verified";
    /// The address already has an account that is not linked to this identity.
    public static final String ACCOUNT_EXISTS = "office_account_exists";
    /// The registration policy does not let the address open an account.
    public static final String REGISTRATION_REFUSED = "office_registration_refused";

    private final FederatedIdentityRepository identities;
    private final Accounts accounts;
    private final RegistrationPolicy policy;
    private final Invites invites;
    private final ServerSettings settings;

    /// The refusal code for a provider the administrator has not allowed.
    public static final String PROVIDER_DISABLED = "provider-disabled";

    public FederatedAccounts(FederatedIdentityRepository identities, Accounts accounts,
            RegistrationPolicy policy, Invites invites, ServerSettings settings) {
        this.settings = settings;
        this.identities = identities;
        this.accounts = accounts;
        this.policy = policy;
        this.invites = invites;
    }

    /// Whether `id` is one of the comma separated `list`, compared without case.
    static boolean listed(String list, String id) {
        int from = 0;
        while (from <= list.length()) {
            int comma = list.indexOf(',', from);
            int end = comma < 0 ? list.length() : comma;
            if (list.substring(from, end).trim().equalsIgnoreCase(id)) {
                return true;
            }
            from = end + 1;
        }
        return false;
    }

    /// The local user name for `subject` at `registrationId`, opening and
    /// linking an account on the first sign-in when the policy allows.
    ///
    /// @param email the address the provider gave, or null
    /// @param emailVerified whether the provider vouches for it
    /// @throws FederatedRefusal with one of the codes above
    public String localAccount(String registrationId, String subject, String email,
            boolean emailVerified) throws IOException {
        if (registrationId == null || registrationId.length() == 0 || subject == null
                || subject.length() == 0) {
            throw new FederatedRefusal(EMAIL_NOT_VERIFIED,
                    "The identity provider did not say who you are.");
        }
        // before the linked lookup: turning a provider off also stops people it already signed in
        String allowed = settings == null ? "" : settings.get(ServerSettings.SIGNIN_PROVIDERS, "");
        if (allowed.length() > 0 && !listed(allowed, registrationId)) {
            throw new FederatedRefusal(PROVIDER_DISABLED,
                    "Your organization does not allow signing in with this provider.");
        }
        String linked = identities.findUsername(registrationId, subject);
        if (linked != null) {
            if (!accounts.exists(linked)) {
                throw new FederatedRefusal(ACCOUNT_UNAVAILABLE,
                        "The account this sign-in belongs to no longer exists.");
            }
            return linked;
        }
        String address = Accounts.email(email);
        if (!emailVerified || !Accounts.looksLikeEmail(address)) {
            throw new FederatedRefusal(EMAIL_NOT_VERIFIED, "The identity provider did not give "
                    + "an e-mail address it has verified, so no account can be opened for you.");
        }
        if (accounts.exists(address)) {
            // Never linked on the address alone; the refusal page asks for the
            // account's password, and [#link] ties the two once it was given.
            throw new FederatedRefusal(ACCOUNT_EXISTS, address + " already has an account here "
                    + "that signs in with a password. Enter that password to use this sign-in "
                    + "for it from now on.", registrationId, subject, address);
        }
        String refused = policy.refusal(address, invites.waiting(address));
        if (refused != null) {
            throw new FederatedRefusal(REGISTRATION_REFUSED, refused);
        }
        accounts.createFederated(address);
        // Of two sign-ins racing to link the same identity, both get the
        // account the table kept.
        return identities.link(registrationId, subject, address);
    }

    /// Ties `subject` at `registrationId` to `username`, an account whose
    /// password was just given, so the provider signs it in from now on.
    ///
    /// @return whether the identity is now linked to `username`; false when it
    ///     was linked to another account in the meantime
    public boolean link(String registrationId, String subject, String username)
            throws IOException {
        if (!accounts.exists(username)) {
            return false;
        }
        return username.equals(identities.link(registrationId, subject, username));
    }
}
