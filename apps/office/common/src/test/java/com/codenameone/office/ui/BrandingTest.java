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

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Container;
import com.codename1.ui.Label;
import com.codename1.ui.plaf.UIManager;
import com.codenameone.office.api.PolicyDto;
import com.codenameone.office.server.OrgPolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@CodenameOneTest
public class BrandingTest {
    private static PolicyDto brand(String primary, String accent) {
        return new PolicyDto("Acme", "", "", primary, accent, "", "open", "", true, "allowed", "local",
                "", false, 0, false, "", "");
    }

    private static int bg(String uiid) {
        return UIManager.getInstance().getComponentStyle(uiid).getBgColor();
    }

    @Test
    public void policyColorsAreAppliedAndRevertedOnSignOut() {
        OrgPolicy.set(null);
        int top = bg("TopBar");
        int raised = bg("RaisedButton");
        OrgPolicy.set(brand("#123456", "#abcdef"));
        assertTrue(Branding.isApplied());
        assertEquals(0x123456, bg("TopBar"));
        assertEquals(0x123456, bg("TitleArea"));
        assertEquals(0xabcdef, bg("RaisedButton"));
        Container h = Branding.header();
        assertNotNull(h, "the header shows the organization");
        Object name = h.getComponentAt(0);
        assertTrue(name instanceof Label);
        assertEquals("Acme", ((Label) name).getText());

        OrgPolicy.set(brand("#00ff00", ""));
        assertEquals(0x00ff00, bg("TopBar"), "a new policy replaces the old branding");
        assertEquals(raised, bg("RaisedButton"), "and drops what it no longer sets");

        OrgPolicy.set(null);
        assertFalse(Branding.isApplied());
        assertEquals(top, bg("TopBar"), "signing out restores the theme");
        assertEquals(raised, bg("RaisedButton"));
        assertNull(Branding.header());
    }
}
