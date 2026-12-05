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

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.security.oauth2.client.InMemoryFederatedIdentityRepository;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.account.DemoAccounts;
import com.codenameone.office.server.account.FederatedAccounts;
import com.codenameone.office.server.account.FederatedRefusal;
import com.codenameone.office.server.account.Invites;
import com.codenameone.office.server.account.RegistrationPolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The link table, not the address, names the account.
@BackendTest
class FederatedAccountsTest {
    @Autowired
    private Accounts accounts;
    @Autowired
    private Invites invites;
    @Autowired
    private MockMvc mvc;

    private FederatedAccounts federated(String mode, String domains) {
        return new FederatedAccounts(new InMemoryFederatedIdentityRepository(), accounts,
                new RegistrationPolicy(mode, domains, false), invites, null);
    }

    private static String code(Runnable signIn) {
        return assertThrows(FederatedRefusal.class, signIn::run).code();
    }

    @Test
    void theFirstSignInOpensAndLinksAnAccountAndTheLinkDecidesAfter() throws Exception {
        FederatedAccounts open = federated("open", "");
        assertEquals("fed-new@corp.test", open.localAccount("corp", "sub-1", "Fed-New@Corp.test",
                true));
        assertTrue(accounts.exists("fed-new@corp.test"));
        // Later sign-ins go by the link: a changed or missing address is not consulted.
        assertEquals("fed-new@corp.test", open.localAccount("corp", "sub-1", null, false));
        assertEquals("fed-new@corp.test", open.localAccount("corp", "sub-1",
                "someone-else@corp.test", true));
        // The same subject at another provider is somebody else.
        assertEquals(FederatedAccounts.EMAIL_NOT_VERIFIED,
                code(() -> sneaky(() -> open.localAccount("other", "sub-1", null, false))));
        // An account opened through a provider has no password anybody knows.
        assertEquals(401, Http.status(mvc, Http.form("/login", "username", "fed-new@corp.test",
                "password", "").header("Host", Http.HOST)));
        assertEquals(401, Http.status(mvc, Http.form("/login", "username", "fed-new@corp.test",
                "password", "a-guess-at-it").header("Host", Http.HOST)));
    }

    @Test
    void anAddressIsNeverEnoughToTakeOverAnAccount() throws Exception {
        String existing = Http.account(accounts, "fed-existing");
        FederatedAccounts open = federated("open", "");
        assertEquals(FederatedAccounts.ACCOUNT_EXISTS,
                code(() -> sneaky(() -> open.localAccount("corp", "sub-2", existing, true))));
        // Unverified addresses open nothing.
        assertEquals(FederatedAccounts.EMAIL_NOT_VERIFIED,
                code(() -> sneaky(() -> open.localAccount("corp", "sub-3", "fed-u@corp.test",
                        false))));
        assertFalse(accounts.exists("fed-u@corp.test"));
    }

    @Test
    void theRegistrationPolicyAppliesToFederatedSignUps() throws Exception {
        assertEquals(FederatedAccounts.REGISTRATION_REFUSED, code(() -> sneaky(() ->
                federated("closed", "").localAccount("corp", "sub-4", "fed-c@corp.test", true))));
        assertEquals(FederatedAccounts.REGISTRATION_REFUSED, code(() -> sneaky(() ->
                federated("open", "corp.test").localAccount("corp", "sub-5", "fed-d@else.test",
                        true))));
        FederatedAccounts invite = federated("invite", "");
        assertEquals(FederatedAccounts.REGISTRATION_REFUSED, code(() -> sneaky(() ->
                invite.localAccount("corp", "sub-6", "fed-i@corp.test", true))));
        invites.invite(DemoAccounts.ALICE, "fed-i@corp.test");
        assertEquals("fed-i@corp.test", invite.localAccount("corp", "sub-6", "fed-i@corp.test",
                true));
        assertFalse(invites.waiting("fed-i@corp.test"));
    }

    private interface Call {
        String call() throws Exception;
    }

    private static void sneaky(Call call) {
        try {
            call.call();
        } catch (RuntimeException err) {
            throw err;
        } catch (Exception err) {
            throw new IllegalStateException(err);
        }
    }

}
