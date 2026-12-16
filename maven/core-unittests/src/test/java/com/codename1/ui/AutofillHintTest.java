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
package com.codename1.ui;

import com.codename1.impl.AutofillFields;
import com.codename1.junit.UITestBase;
import com.codename1.ui.layouts.BoxLayout;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The autofill hint vocabulary, how a field resolves its hint, and which fields a port pairs.
public class AutofillHintTest extends UITestBase {

    @Test
    public void passkeyTokenIsAddedOnceAndIgnoredByPurpose() {
        String h = AutofillHint.withPasskeys(AutofillHint.USERNAME);
        assertEquals("username webauthn", h);
        assertEquals(h, AutofillHint.withPasskeys(h));
        assertTrue(AutofillHint.hasPasskeys(h));
        assertFalse(AutofillHint.hasPasskeys(AutofillHint.USERNAME));
        assertEquals("username", AutofillHint.purpose(h));
        assertEquals("current-password", AutofillHint.purpose("Current-Password"));
        assertTrue(AutofillHint.isCredential(AutofillHint.NEW_PASSWORD));
        assertFalse(AutofillHint.isCredential(AutofillHint.POSTAL_CODE));
    }

    @Test
    public void constraintImpliesAHint() {
        assertEquals(AutofillHint.CURRENT_PASSWORD, AutofillHint.fromConstraint(TextArea.PASSWORD));
        assertEquals(AutofillHint.ONE_TIME_CODE,
                AutofillHint.fromConstraint(TextArea.NUMERIC | TextArea.ONE_TIME_CODE));
        assertEquals(AutofillHint.OFF, AutofillHint.fromConstraint(TextArea.ANY | TextArea.SENSITIVE));
        assertEquals(AutofillHint.EMAIL, AutofillHint.fromConstraint(TextArea.EMAILADDR));
        assertEquals(AutofillHint.PHONE, AutofillHint.fromConstraint(TextArea.PHONENUMBER));
        assertNull(AutofillHint.fromConstraint(TextArea.ANY));
    }

    @Test
    public void explicitHintBeatsClientPropertyBeatsConstraint() {
        TextField f = new TextField();
        f.setConstraint(TextArea.PASSWORD);
        assertEquals(AutofillHint.CURRENT_PASSWORD, f.getAutofillHint());
        f.putClientProperty("cn1$autocomplete", "nickname");
        assertEquals("nickname", f.getAutofillHint());
        f.setAutofillHint(AutofillHint.NEW_PASSWORD);
        assertEquals(AutofillHint.NEW_PASSWORD, f.getAutofillHint());
        f.setAutofillHint(null);
        assertEquals("nickname", f.getAutofillHint());
    }

    @Test
    public void textInputConfigCarriesTheHint() {
        TextInputConfig c = new TextInputConfig();
        c.setConstraint(TextArea.PASSWORD);
        assertEquals(AutofillHint.CURRENT_PASSWORD, c.getAutofillHint());
        assertSame(c, c.setAutofillHint(AutofillHint.NEW_PASSWORD));
        assertEquals(AutofillHint.NEW_PASSWORD, c.getAutofillHint());
    }

    @Test
    public void credentialsPairsUsernameWithPasswordAndFallsBackToEmail() {
        Form form = new Form("Sign in", BoxLayout.y());
        TextField email = new TextField();
        email.setConstraint(TextArea.EMAILADDR);
        TextField pass = new TextField();
        pass.setConstraint(TextArea.PASSWORD);
        TextField nothing = new TextField();
        TextField off = new TextField();
        off.setAutofillHint(AutofillHint.OFF);
        form.addAll(email, nothing, pass, off);
        form.show();
        assertEquals(2, AutofillFields.of(form).size());
        TextArea[] pair = AutofillFields.credentials(form);
        assertSame(email, pair[0]);
        assertSame(pass, pair[1]);

        TextField user = new TextField();
        user.setAutofillHint(AutofillHint.USERNAME);
        form.add(user);
        form.revalidate();
        assertSame(user, AutofillFields.credentials(form)[0]);
    }

    @Test
    public void changePasswordFormSavesTheNewPassword() {
        Form form = new Form("Change", BoxLayout.y());
        TextField user = new TextField();
        user.setAutofillHint(AutofillHint.USERNAME);
        TextField current = new TextField();
        current.setAutofillHint(AutofillHint.CURRENT_PASSWORD);
        TextField fresh = new TextField();
        fresh.setAutofillHint(AutofillHint.NEW_PASSWORD);
        form.addAll(user, current, fresh);
        form.show();
        assertSame(fresh, AutofillFields.credentials(form)[1]);
    }

    @Test
    public void twoAccountsOnOneFormArePairedWithinTheirOwnGroup() {
        Form form = new Form("Accounts", BoxLayout.y());
        Container a = new Container(BoxLayout.y());
        TextField userA = new TextField();
        userA.setAutofillHint(AutofillHint.USERNAME);
        TextField passA = new TextField();
        passA.setAutofillHint(AutofillHint.CURRENT_PASSWORD);
        a.addAll(userA, passA);
        Container b = new Container(BoxLayout.y());
        TextField userB = new TextField();
        userB.setAutofillHint(AutofillHint.USERNAME);
        TextField passB = new TextField();
        passB.setAutofillHint(AutofillHint.NEW_PASSWORD);
        b.addAll(userB, passB);
        form.addAll(a, b);
        form.show();
        // the save signal never joins one account's name to another's password
        TextArea[] whole = AutofillFields.credentials(form);
        assertNull(whole[0]);
        assertNull(whole[1]);
        // editing pairs each field with its own group's partner
        assertSame(passA, AutofillFields.credentialsOf(userA)[1]);
        assertSame(userA, AutofillFields.credentialsOf(passA)[0]);
        assertSame(passB, AutofillFields.credentialsOf(userB)[1]);
        assertSame(userB, AutofillFields.credentialsOf(passB)[0]);
    }
}
