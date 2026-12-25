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
package com.codenameone.office.ui;

import com.codename1.settings.Setting;
import com.codename1.settings.Settings;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.UserInput;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/// Settings opened from the file list, before any document has been opened, offers the
/// account's own entries: they were registered with the editor's commands, so that Accounts
/// page held only a placeholder and an administrator found no way to Administration.
@CodenameOneTest
public class SettingsAccountsTest {
    @Test
    public void accountsOffersAdministrationAndSignOutBeforeAnyDocument() throws Exception {
        UserInput.onEdt(OfficePreferences::install);
        for (String key : new String[] {"office.accounts.cloud", "office.accounts.admin",
                "office.accounts.signOut", "office.accounts.delete"}) {
            Setting s = Settings.get(key);
            assertNotNull(s, key);
            assertEquals(OfficePreferences.ACCOUNTS, s.getGroup(), key);
        }
    }
}
