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

import com.codename1.backend.Config;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Value;

import com.codenameone.office.server.settings.ServerSettings;

import java.io.IOException;
import com.codenameone.office.server.Split;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// Who may open an account here, by a password or through an identity provider.
///
/// `office.registration` is one of
///
/// - `open`: anybody may, the default in a development profile;
/// - `invite`: only an address an admin invited (see [Invites]), the default
///   everywhere else;
/// - `closed`: nobody; accounts exist only as the admin seeded them, or were
///   linked before the server was closed.
///
/// `office.registration.domains`, a comma separated list such as
/// `acme.com,acme.co.uk`, narrows any of them to addresses at those domains.
/// The match is exact on the part after the last `@`: `evilacme.com` is not
/// `acme.com`, and neither is `mail.acme.com` unless it is listed.
@Component
public class RegistrationPolicy {
    public static final String OPEN = "open";
    public static final String INVITE = "invite";
    public static final String CLOSED = "closed";

    private final String mode;
    private ServerSettings settings;
    private final List<String> domains;

    @Autowired
    public RegistrationPolicy(Config config,
            @Value("${office.registration:}") String mode,
            @Value("${office.registration.domains:}") String domains, ServerSettings settings) {
        this(mode, domains, config.isDevelopmentProfile());
        // An administrator's stored office.registration replaces the default; a property
        // still wins, as it does for every server setting.
        this.settings = settings;
    }

    /// The policy itself, for tests: `mode` empty takes the default for the
    /// kind of profile.
    public RegistrationPolicy(String mode, String domains, boolean developmentProfile) {
        String chosen = Accounts.email(mode);
        if (chosen.length() == 0) {
            chosen = developmentProfile ? OPEN : INVITE;
        }
        if (!OPEN.equals(chosen) && !INVITE.equals(chosen) && !CLOSED.equals(chosen)) {
            throw new IllegalStateException("office.registration is " + mode
                    + "; it has to be open, invite or closed");
        }
        this.mode = chosen;
        List<String> list = new ArrayList<String>();
        if (domains != null) {
            for (String part : Split.on(domains, ',')) {
                String domain = Accounts.email(part);
                while (domain.startsWith("@")) {
                    domain = domain.substring(1);
                }
                if (domain.length() > 0) {
                    list.add(domain);
                }
            }
        }
        this.domains = Collections.unmodifiableList(list);
    }

    /// `open`, `invite` or `closed`.
    public String mode() {
        if (settings != null) {
            try {
                String chosen = Accounts.email(settings.get(ServerSettings.REGISTRATION, ""));
                if (OPEN.equals(chosen) || INVITE.equals(chosen) || CLOSED.equals(chosen)) {
                    return chosen;
                }
            } catch (IOException err) {
                return mode;
            }
        }
        return mode;
    }

    /// The domains addresses must be at; empty for any.
    public List<String> domains() {
        return domains;
    }

    /// Whether an address is at one of the allowed domains, or any is allowed.
    public boolean allowsDomain(String email) {
        if (domains.isEmpty()) {
            return true;
        }
        String address = Accounts.email(email);
        int at = address.lastIndexOf('@');
        if (at < 1) {
            return false;
        }
        return domains.contains(address.substring(at + 1));
    }

    /// The reason `email` may not open an account, or null when it may.
    /// `invited` says whether an invitation for it is waiting.
    public String refusal(String email, boolean invited) {
        if (CLOSED.equals(mode())) {
            return "This server is not opening new accounts. Ask its administrator for one.";
        }
        if (!allowsDomain(email)) {
            return "Accounts here are for addresses at " + String.join(", ", domains) + " only.";
        }
        if (INVITE.equals(mode()) && !invited) {
            return "Accounts here are by invitation. Ask an administrator to invite "
                    + Accounts.email(email) + ".";
        }
        return null;
    }

    /// Answers 403 with the reason when `email` may not open an account.
    public void check(String email, boolean invited) {
        String refused = refusal(email, invited);
        if (refused != null) {
            throw new ResponseStatusException(403, refused);
        }
    }
}
