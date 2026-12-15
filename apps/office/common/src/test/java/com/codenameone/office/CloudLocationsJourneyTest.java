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
package com.codenameone.office;

import com.codename1.io.Preferences;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codenameone.office.server.OfficeServer;
import com.codenameone.office.ui.AppMenus;
import com.codenameone.office.ui.OfficeScreensTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A person who keeps their files in Google Docs or Office 365 finds them: File has Open from
/// Google Drive and Open from OneDrive, the home window's sidebar has a Locations section with
/// both and Add Account, and the first time a sign-in is explained before the browser opens.
/// Connect to Server offers our cloud server first.
@CodenameOneTest
public class CloudLocationsJourneyTest {
    private static OfficeApp app;

    @BeforeAll
    public static void start() throws Exception {
        OfficeScreensTest.installTheme();
        UserInput.onEdt(() -> {
            app = new OfficeApp();
            app.init(null);
            app.start();
            app.showFiles();
        });
        UserInput.settle();
    }

    @AfterAll
    public static void restore() throws Exception {
        UserInput.onEdt(() -> {
            dismiss();
            com.codename1.ui.Toolbar.setGlobalToolbar(false);
        });
        Preferences.delete("office.advertised.office.google.clientId");
        OfficeScreensTest.restoreMode();
    }

    @Test
    public void theFileMenuAndTheSidebarOfferBothClouds() throws Exception {
        Form home = Display.getInstance().getCurrent();
        AppMenus menus = AppMenus.of(home);
        assertNotNull(menus, "the home window has menus");
        assertTrue(menus.paths().contains("File/Open from Google Drive..."), "File: " + menus.paths());
        assertTrue(menus.paths().contains("File/Open from OneDrive..."), "File: " + menus.paths());
        assertNotNull(named("place.google"), "the sidebar lists Google Drive");
        assertNotNull(named("place.microsoft"), "the sidebar lists OneDrive");
        assertNotNull(named("place.addAccount"), "the sidebar has Add Account");
        boolean heading = false;
        for (Component c : UserInput.shown()) {
            heading |= c instanceof Label && "Locations".equals(((Label) c).getText());
        }
        assertTrue(heading, "under a Locations heading");
    }

    @Test
    public void aCloudThatIsNotSetUpWalksThroughTheSetup() throws Exception {
        // OneDrive: Google Drive needs no setup any more (it signs in with Google's own page),
        // and that sign-in is not what this test is about
        Preferences.delete("office.advertised.office.microsoft.clientId");
        String text = menuForm("File/Open from OneDrive...", "Connect-intro");
        assertTrue(text.contains("Why a setup step?"), text);
        assertTrue(text.contains("Register the app"), text);
        assertFalse(text.contains("codename1.arg"), "no build hint is named: " + text);
    }

    @Test
    public void theFirstSignInWaitsForTheBrowser() throws Exception {
        // a deployment that registered the app with Microsoft; the browser is a fake that waits
        Preferences.set("office.advertised.office.microsoft.clientId", "test-client");
        com.codenameone.office.storage.CloudAccounts.use(null, null,
                new com.codenameone.office.storage.RedirectCatcher() {
                    private boolean gone;

                    @Override
                    public String redirectUri() {
                        return "http://127.0.0.1:47811/";
                    }

                    @Override
                    public synchronized String await(String url) throws java.io.IOException {
                        long end = System.currentTimeMillis() + 10000;
                        while (!gone && System.currentTimeMillis() < end) {
                            try {
                                wait(50);
                            } catch (InterruptedException ex) {
                                break;
                            }
                        }
                        throw new java.io.IOException("cancelled");
                    }

                    @Override
                    public synchronized void cancel() {
                        gone = true;
                        notifyAll();
                    }
                });
        try {
            String text = menuForm("File/Open from OneDrive...", "Connect-waiting");
            assertTrue(text.contains("Finish signing in in your browser"), text);
        } finally {
            com.codenameone.office.storage.CloudAccounts.cancelSignIn();
            com.codenameone.office.storage.CloudAccounts.use(null, null, null);
            Preferences.delete("office.advertised.office.microsoft.clientId");
        }
    }

    @Test
    public void connectToServerOffersOurServer() throws Exception {
        assertEquals("http://localhost:8080", OfficeServer.DEFAULT_SERVER);
        CN.callSerially(() -> AppMenus.of(Display.getInstance().getCurrent()).invoke("File/Connect to Server..."));
        UserInput.settle();
        // the guided onboarding: each choice explained, the hosted one naming our server
        boolean offered = false;
        boolean explained = false;
        for (Component c : UserInput.shown()) {
            if (c instanceof TextArea) {
                String t = ((TextArea) c).getText();
                offered |= t != null && t.contains(OfficeServer.DEFAULT_SERVER);
                explained |= t != null && t.contains("Your administrator runs Quantum Office");
            }
        }
        UserInput.onEdt(() -> {
            dismiss();
            app.showFiles();
        });
        UserInput.settle();
        assertTrue(offered, "the hosted choice names our server");
        assertTrue(explained, "the organization choice says what a server is");
    }

    // runs a menu entry that shows a dialog, and answers the dialog's text once it is closed
    // runs a menu path that opens the guided connection and returns its text once `body` shows
    private static String menuForm(final String path, final String body) throws Exception {
        CN.callSerially(() -> AppMenus.of(Display.getInstance().getCurrent()).invoke(path));
        long end = System.currentTimeMillis() + 10000;
        while (named(body) == null && System.currentTimeMillis() < end) {
            UserInput.settle();
        }
        assertNotNull(named(body), path + " shows " + body);
        StringBuilder text = new StringBuilder();
        for (Component c : UserInput.shown()) {
            if (c instanceof TextArea) {
                text.append(((TextArea) c).getText()).append('\n');
            } else if (c instanceof Label) {
                text.append(((Label) c).getText()).append('\n');
            }
        }
        UserInput.onEdt(() -> app.showFiles());
        UserInput.settle();
        return text.toString();
    }

    private static void dismiss() {
        if (Display.getInstance().getCurrent() instanceof Dialog) {
            ((Dialog) Display.getInstance().getCurrent()).dispose();
        }
    }

    private static Component named(String name) {
        for (Component c : UserInput.shown()) {
            if (name.equals(c.getName())) {
                return c;
            }
        }
        return null;
    }
}
