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
import com.codenameone.office.api.InviteDto;

/// Invitations: an admin names an address, and the first account opened for
/// it -- with a password or through an identity provider -- uses the
/// invitation up.
@Component
public class Invites {
    private final InviteRepository invites;

    public Invites(InviteRepository invites) {
        this.invites = invites;
    }

    /// Invites `email` on behalf of `admin`; inviting it again replaces the
    /// first invitation. 400 for something that is not an address.
    public InviteDto invite(String admin, String email) {
        String address = Accounts.email(email);
        if (!Accounts.looksLikeEmail(address)) {
            throw new ResponseStatusException(400, "That is not an e-mail address");
        }
        Invite invite = new Invite();
        invite.setEmail(address);
        invite.setInvitedBy(admin);
        invite.setCreated(System.currentTimeMillis());
        if (invites.findById(address) != null) {
            invites.save(invite);
        } else {
            invites.insert(invite);
        }
        return new InviteDto(address, admin);
    }

    /// Whether an invitation for `email` is waiting.
    public boolean waiting(String email) {
        return invites.findById(Accounts.email(email)) != null;
    }

    /// Uses the invitation for `email` up, if there is one.
    public void used(String email) {
        String address = Accounts.email(email);
        if (invites.findById(address) != null) {
            invites.deleteById(address);
        }
    }
}
