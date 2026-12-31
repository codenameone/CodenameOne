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
package com.codename1.io.oidc;

import com.codename1.junit.UITestBase;
import com.codename1.ui.CN;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

public class SystemBrowserRedirectTest extends UITestBase {

    @Test
    public void noPlatformRedirectUnlessThePortAnswers() {
        CN.setProperty(SystemBrowser.PLATFORM_REDIRECT_PROPERTY, "");
        assertNull(SystemBrowser.getPlatformRedirectUri());
    }

    /// The popup of a port with its own redirect page hears from that page alone, so a
    /// sign-in that returns to another address is not the port's to run.
    @Test
    public void onlyThePortsOwnPageGoesToThePortsPopup() throws Exception {
        final java.util.List<String> asked = java.util.Collections.synchronizedList(new java.util.ArrayList<String>());
        final String page = "https://app.example.com/office/oauth-redirect.html";
        SystemBrowser.setProvider(new OidcBrowserNative() {
            @Override
            public boolean isSupported() {
                return true;
            }

            @Override
            public String startAuthorization(String authUrl, String redirectScheme) {
                asked.add(authUrl);
                return page + "?code=1";
            }
        });
        CN.setProperty(SystemBrowser.PLATFORM_REDIRECT_PROPERTY, page);
        try {
            SystemBrowser.authenticate("https://login.example.com/own", "https://app.example.com/mine");
            SystemBrowser.authenticate("https://login.example.com/page", page);
            for (int i = 0; i < 200 && asked.isEmpty(); i++) {
                Thread.sleep(10);
            }
            Thread.sleep(50);
            assertEquals(java.util.Collections.singletonList("https://login.example.com/page"), asked);
        } finally {
            CN.setProperty(SystemBrowser.PLATFORM_REDIRECT_PROPERTY, "");
            SystemBrowser.setProvider(null);
        }
    }

    @Test
    public void thePortsRedirectPageIsReported() {
        String page = "https://app.example.com/office/oauth-redirect.html";
        CN.setProperty(SystemBrowser.PLATFORM_REDIRECT_PROPERTY, page);
        try {
            assertEquals(page, SystemBrowser.getPlatformRedirectUri());
        } finally {
            CN.setProperty(SystemBrowser.PLATFORM_REDIRECT_PROPERTY, "");
        }
    }
}
