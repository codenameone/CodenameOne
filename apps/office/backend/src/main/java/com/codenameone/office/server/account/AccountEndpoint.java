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

import com.codename1.appkit.server.Caller;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codenameone.office.api.AccountApiServer;
import com.codenameone.office.api.DeleteAccountDto;
import com.codenameone.office.api.InviteDto;
import com.codenameone.office.api.RegisterDto;
import com.codenameone.office.api.UserDto;
import com.codenameone.office.server.policy.Policies;

/// The account half of the contract, [com.codenameone.office.api.AccountApi].
@Component
public class AccountEndpoint implements AccountApiServer {
    private final Accounts accounts;
    private final Invites invites;
    private final Policies policies;
    private final AccountDeletion deletion;

    public AccountEndpoint(Accounts accounts, Invites invites, Policies policies, AccountDeletion deletion) {
        this.deletion = deletion;
        this.policies = policies;
        this.accounts = accounts;
        this.invites = invites;
    }

    /// Admins only; the role is read from the account on every request, so
    /// one withdrawn takes effect at once.
    @Override
    public InviteDto invite(InviteDto request) throws Exception {
        String admin = Caller.name();
        if (!Caller.hasRole(Accounts.ADMIN)) {
            throw new ResponseStatusException(403, "Only an administrator can invite people");
        }
        InviteDto made = invites.invite(admin, request == null ? null : request.email());
        policies.record(admin, Policies.INVITED, request == null ? "" : Accounts.email(request.email()), "");
        return made;
    }

    @Override
    public UserDto register(RegisterDto request) throws Exception {
        return accounts.register(request);
    }

    @Override
    public UserDto delete(DeleteAccountDto request) throws Exception {
        String who = Caller.name();
        deletion.delete(who, request == null ? null : request.email(), request == null ? null : request.password());
        return new UserDto(who);
    }

    @Override
    public UserDto me() throws Exception {
        return new UserDto(Caller.name());
    }
}
