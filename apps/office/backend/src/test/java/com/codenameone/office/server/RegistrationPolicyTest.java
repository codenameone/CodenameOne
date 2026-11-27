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

import com.codenameone.office.server.account.RegistrationPolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegistrationPolicyTest {
    @Test
    void theDefaultIsOpenInDevelopmentAndByInvitationElsewhere() {
        assertEquals(RegistrationPolicy.OPEN, new RegistrationPolicy("", "", true).mode());
        assertEquals(RegistrationPolicy.INVITE, new RegistrationPolicy("", "", false).mode());
        assertEquals(RegistrationPolicy.CLOSED, new RegistrationPolicy(" Closed ", "", true).mode());
        assertThrows(IllegalStateException.class, () -> new RegistrationPolicy("maybe", "", true));
    }

    @Test
    void openLetsAnybodyInAndClosedNobody() {
        assertNull(new RegistrationPolicy("open", "", false).refusal("a@b.example", false));
        RegistrationPolicy closed = new RegistrationPolicy("closed", "", false);
        assertNotNull(closed.refusal("a@b.example", false));
        assertNotNull(closed.refusal("a@b.example", true));
    }

    @Test
    void invitationsAreWhatAnInviteServerTakes() {
        RegistrationPolicy invite = new RegistrationPolicy("invite", "", false);
        assertNotNull(invite.refusal("a@b.example", false));
        assertNull(invite.refusal("a@b.example", true));
    }

    @Test
    void domainsMatchExactlyAndWithoutRegardToCase() {
        RegistrationPolicy acme = new RegistrationPolicy("open", " Acme.com, @acme.co.uk ,", false);
        assertEquals(2, acme.domains().size());
        assertTrue(acme.allowsDomain("Jo@ACME.com"));
        assertTrue(acme.allowsDomain("jo@acme.co.uk"));
        assertFalse(acme.allowsDomain("jo@evilacme.com"));
        assertFalse(acme.allowsDomain("jo@mail.acme.com"));
        assertFalse(acme.allowsDomain("jo@acme.com.evil.example"));
        assertFalse(acme.allowsDomain("acme.com"));
        assertNotNull(acme.refusal("jo@other.example", false));
        // An invitation does not get round the domains.
        assertNotNull(new RegistrationPolicy("invite", "acme.com", false)
                .refusal("jo@other.example", true));
        assertNull(new RegistrationPolicy("invite", "acme.com", false).refusal("jo@acme.com", true));
    }
}
