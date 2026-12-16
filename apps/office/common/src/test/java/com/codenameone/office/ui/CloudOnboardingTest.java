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
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.components.SpanLabel;
import com.codename1.ui.TextField;
import com.codenameone.office.server.AdminCenter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The guided choice of where documents live, and the Administration hub: every choice
/// is explained, a server address is tested before sign-in, and a failure says what to do.
@CodenameOneTest
public class CloudOnboardingTest {
    @AfterEach
    public void tearDown() {
        CloudOnboarding.use(null);
    }

    @Test
    public void failuresAreExplainedByCause() {
        assertTrue(CloudOnboarding.explain("office.example.com", 0).contains("VPN"));
        assertTrue(CloudOnboarding.explain("office.example.com", 404).contains("not a Quantum Office server"));
        assertTrue(CloudOnboarding.explain("office.example.com", 503).contains("try again"));
        assertTrue(CloudOnboarding.explain("", 0).contains("Type the address"));
    }

    @Test
    public void aConfiguredHostedServerIsOfferedByItsAddress() throws Exception {
        final Container[] p = new Container[1];
        com.codename1.ui.Display.getInstance().setProperty(
                com.codenameone.office.server.OfficeServer.HOSTED_PROPERTY, "https://office.example.org");
        try {
            com.codenameone.office.UserInput.onEdt(() -> p[0] = CloudOnboarding.panel(listener(new boolean[1])));
        } finally {
            com.codename1.ui.Display.getInstance().setProperty(
                    com.codenameone.office.server.OfficeServer.HOSTED_PROPERTY, "http://localhost:8080");
        }
        assertNotNull(find(p[0], "Choice-Hosted"));
        // a localhost address is the development server and is never offered
        assertNull(com.codenameone.office.server.OfficeServer.hostedServer());
    }

    @Test
    public void theServerStepTestsTheAddressAndExplainsAFailure() throws Exception {
        final List<String> tried = new ArrayList<String>();
        CloudOnboarding.use((host, done, failed) -> {
            tried.add(host);
            failed.failed(0, "Could not reach " + host);
        });
        final boolean[] connected = new boolean[1];
        final Container[] p = new Container[1];
        com.codenameone.office.UserInput.onEdt(() -> p[0] = CloudOnboarding.panel(listener(connected)));
        assertNotNull(find(p[0], "Choice-Local"));
        assertNotNull(find(p[0], "Choice-Org"));
        // no hosted server is configured in a plain build: the choice is not offered
        assertNull(find(p[0], "Choice-Hosted"));
        com.codenameone.office.UserInput.onEdt(() -> {
            ((TextField) find(p[0], "ServerAddress")).setText("office.example.com");
            Button b = (Button) find(p[0], "TestConnection");
            b.pressed();
            b.released();
        });
        assertEquals("office.example.com", tried.get(0));
        String shown = ((SpanLabel) find(p[0], "ConnectionResult")).getText();
        assertTrue(shown.contains("Nothing answered at office.example.com"), shown);
        assertTrue(!connected[0]);
    }

    @Test
    public void aDriveWithoutAClientIdIsStillOneClickAway() throws Exception {
        final Container[] p = new Container[1];
        final boolean[] chosen = new boolean[1];
        com.codenameone.office.UserInput.onEdt(() -> p[0] = CloudOnboarding.panel(new CloudOnboarding.Listener() {
            @Override
            public void localOnly() {
            }

            @Override
            public void connected() {
            }

            @Override
            public void cloudDrive(String key) {
                chosen[0] = "google".equals(key);
            }
        }));
        // no build hint in sight: the button leads to the guided setup
        Button b = (Button) find(p[0], "Drive-google");
        assertNotNull(b);
        assertEquals("Connect Google Drive", b.getText());
        com.codenameone.office.UserInput.onEdt(() -> {
            b.pressed();
            b.released();
        });
        assertTrue(chosen[0]);
    }

    @Test
    public void administrationSaysWhereYouStand() throws Exception {
        assertTrue(AdminCenter.status(false, false, null, null).contains("Not signed in"));
        assertTrue(AdminCenter.status(true, false, "Acme", "a@acme.example").contains("not an administrator"));
        assertTrue(AdminCenter.status(true, true, "Acme", "a@acme.example").contains("an administrator"));
        final Container[] p = new Container[1];
        com.codenameone.office.UserInput.onEdt(() -> p[0] = AdminCenter.panel());
        assertNotNull(find(p[0], "ServerStatus"));
    }

    private static CloudOnboarding.Listener listener(final boolean[] connected) {
        return new CloudOnboarding.Listener() {
            @Override
            public void localOnly() {
            }

            @Override
            public void connected() {
                connected[0] = true;
            }

            @Override
            public void cloudDrive(String key) {
            }
        };
    }

    private static Component find(Container c, String name) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (name.equals(k.getName())) {
                return k;
            }
            if (k instanceof Container) {
                Component f = find((Container) k, name);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }
}
