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

import com.codename1.backend.Base64Url;
import com.codename1.backend.Crypto;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codename1.backend.security.core.userdetails.JdbcUserDetailsManager;
import com.codename1.backend.security.GrantedAuthority;
import com.codename1.backend.security.core.userdetails.User;
import com.codename1.backend.security.core.userdetails.UserDetails;
import com.codename1.backend.security.crypto.PasswordEncoder;
import com.codenameone.office.api.RegisterDto;
import com.codenameone.office.api.UserDto;

import com.codenameone.office.server.settings.ServerSettings;

import java.io.IOException;

/// Local accounts. The user name is the e-mail address, folded to lower case by
/// hand (ASCII only, so the fold does not depend on the server's locale).
///
/// Opening one, by a password here or through an identity provider, is the
/// [RegistrationPolicy]'s to allow.
@Component
public class Accounts {
    /// The one role every account has.
    public static final String ROLE = "USER";
    /// What the first admin (`office.admin.email`) holds besides: inviting.
    public static final String ADMIN = "ADMIN";
    /// The role of an account an identity provider created, which has no password
    /// anybody knows. It grants nothing; it says a password cannot be asked for.
    public static final String NO_PASSWORD = "NO_PASSWORD";
    static final int MIN_PASSWORD = 8;
    static final int MAX_EMAIL = 190;

    private final JdbcUserDetailsManager users;
    private final PasswordEncoder encoder;
    private final RegistrationPolicy policy;
    private final Invites invites;

    private final ServerSettings settings;

    public Accounts(JdbcUserDetailsManager users, PasswordEncoder encoder,
            RegistrationPolicy policy, Invites invites, ServerSettings settings) {
        this.settings = settings;
        this.users = users;
        this.encoder = encoder;
        this.policy = policy;
        this.invites = invites;
    }

    /// Opens an account. 400 for an address or a password that will not do,
    /// 403 when the registration policy does not allow it, 409 for an address
    /// that already has one.
    public UserDto register(RegisterDto request) throws IOException {
        if (request == null) {
            throw new ResponseStatusException(400, "Say which e-mail and password to use");
        }
        String username = email(request.email());
        if (!looksLikeEmail(username)) {
            throw new ResponseStatusException(400, "That is not an e-mail address");
        }
        String password = request.password();
        if (password == null || password.length() < MIN_PASSWORD || password.length() > 200) {
            throw new ResponseStatusException(400,
                    "A password needs at least " + MIN_PASSWORD + " characters");
        }
        if (users.userExists(username)) {
            throw new ResponseStatusException(409, "That e-mail already has an account");
        }
        if (settings.stored(ServerSettings.ADMIN_CLAIMED).isEmpty()) {
            // First run: the first account on a server nobody administers yet becomes its
            // administrator, whatever the registration mode, so a private server needs no
            // configuration file to get its first admin.
            createAdmin(username, password);
            invites.used(username);
            return new UserDto(username);
        }
        policy.check(username, invites.waiting(username));
        create(username, password);
        invites.used(username);
        return new UserDto(username);
    }

    /// Opens an account for somebody an identity provider signed in, with a
    /// password nobody knows: they sign in through the provider. The caller
    /// has checked the policy and that the name is free.
    @Transactional(rollbackFor = IOException.class)
    public void createFederated(String username) throws IOException {
        String unknowable = Base64Url.encode(Crypto.randomBytes(32));
        users.createUser(User.withUsername(username).password(encoder.encode(unknowable))
                .roles(ROLE, NO_PASSWORD).build());
        invites.used(username);
    }

    /// The roles `existing` has once it is, or is no longer, an administrator. Every
    /// place that rewrites an account's roles goes through here, so the mark of an
    /// account with no password ([#NO_PASSWORD]) is not lost with the change.
    ///
    /// #### Parameters
    ///
    /// - `existing`: the account as stored
    /// - `admin`: whether it is to be an administrator
    ///
    /// #### Returns
    ///
    /// the role names
    public static String[] rolesOf(UserDetails existing, boolean admin) {
        boolean noPassword = false;
        for (GrantedAuthority held : existing.getAuthorities()) {
            noPassword |= ("ROLE_" + NO_PASSWORD).equals(held.getAuthority());
        }
        if (admin) {
            return noPassword ? new String[] {ROLE, ADMIN, NO_PASSWORD} : new String[] {ROLE, ADMIN};
        }
        return noPassword ? new String[] {ROLE, NO_PASSWORD} : new String[] {ROLE};
    }

    /// Creates the first admin, or makes the account of that name one.
    @Transactional(rollbackFor = IOException.class)
    public void createAdmin(String username, String password) throws IOException {
        if (settings.stored(ServerSettings.ADMIN_CLAIMED).isEmpty()) {
            settings.generated(ServerSettings.ADMIN_CLAIMED, username);
            // First run: the address the first administrator reached the server at is
            // the best guess at its public address; they can correct it in the settings.
            com.codename1.backend.security.SecurityExchange exchange =
                    com.codename1.backend.security.SecurityExchange.current();
            if (exchange != null) {
                com.codename1.backend.HttpServer.Request r = exchange.getRequest();
                settings.prefillAddress(ServerSettings.SERVER, exchange.isSecure() ? "https" : "http",
                        r.getHeader("Host"), r.getHeader("X-Forwarded-Proto"),
                        r.getHeader("X-Forwarded-Host"));
            }
        }
        if (!users.userExists(username)) {
            users.createUser(User.withUsername(username).password(encoder.encode(password))
                    .roles(ROLE, ADMIN).build());
            return;
        }
        UserDetails existing = users.loadUserByUsername(username);
        for (GrantedAuthority held : existing.getAuthorities()) {
            if (("ROLE_" + ADMIN).equals(held.getAuthority())) {
                return;
            }
        }
        users.updateUser(User.withUsername(username).password(existing.getPassword())
                .roles(rolesOf(existing, true)).build());
    }

    /// Whether a folded address has the shape of one.
    static boolean looksLikeEmail(String username) {
        return username.length() >= 3 && username.length() <= MAX_EMAIL
                && username.indexOf('@') >= 1 && username.indexOf('@') < username.length() - 1
                && username.indexOf(' ') < 0;
    }

    /// Creates the sign-in; the caller has checked the name is free.
    @Transactional(rollbackFor = IOException.class)
    void create(String username, String password) throws IOException {
        users.createUser(User.withUsername(username).password(encoder.encode(password))
                .roles(ROLE).build());
    }

    /// Whether the account holds [#ADMIN].
    public boolean isAdmin(String username) {
        if (!exists(username)) {
            return false;
        }
        for (GrantedAuthority held : users.loadUserByUsername(username).getAuthorities()) {
            if (("ROLE_" + ADMIN).equals(held.getAuthority())) {
                return true;
            }
        }
        return false;
    }

    /// Whether the account exists.
    public boolean exists(String username) {
        return username != null && users.userExists(username);
    }

    /// The address as a user name: trimmed and folded to lower case.
    public static String email(String address) {
        if (address == null) {
            return "";
        }
        String trimmed = address.trim();
        StringBuilder out = new StringBuilder(trimmed.length());
        for (int iter = 0; iter < trimmed.length(); iter++) {
            char c = trimmed.charAt(iter);
            out.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return out.toString();
    }
}
