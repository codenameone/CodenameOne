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

import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codename1.backend.security.core.userdetails.JdbcUserDetailsManager;
import com.codename1.backend.security.core.userdetails.User;
import com.codename1.backend.security.crypto.PasswordEncoder;
import com.codenameone.office.api.RegisterDto;
import com.codenameone.office.api.UserDto;

import java.io.IOException;

/// Local accounts. The user name is the e-mail address, folded to lower case by
/// hand (ASCII only, so the fold does not depend on the server's locale).
@Component
public class Accounts {
    /// The one role every account has.
    public static final String ROLE = "USER";
    static final int MIN_PASSWORD = 8;
    static final int MAX_EMAIL = 190;

    private final JdbcUserDetailsManager users;
    private final PasswordEncoder encoder;

    public Accounts(JdbcUserDetailsManager users, PasswordEncoder encoder) {
        this.users = users;
        this.encoder = encoder;
    }

    /// Opens an account. 400 for an address or a password that will not do,
    /// 409 for an address that already has one.
    public UserDto register(RegisterDto request) throws IOException {
        if (request == null) {
            throw new ResponseStatusException(400, "Say which e-mail and password to use");
        }
        String username = email(request.email());
        if (username.length() < 3 || username.length() > MAX_EMAIL || username.indexOf('@') < 1
                || username.indexOf(' ') >= 0) {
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
        create(username, password);
        return new UserDto(username);
    }

    /// Creates the sign-in; the caller has checked the name is free.
    @Transactional(rollbackFor = IOException.class)
    void create(String username, String password) throws IOException {
        users.createUser(User.withUsername(username).password(encoder.encode(password))
                .roles(ROLE).build());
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
