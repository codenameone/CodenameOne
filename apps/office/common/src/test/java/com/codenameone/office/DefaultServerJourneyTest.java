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
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Dialog;
import com.codename1.ui.Form;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.server.OfficeServer;
import com.codenameone.office.ui.OfficeScreensTest;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The app connects to its default server by itself and offers it among the places as Server;
/// it used to say Connect to server until someone went through the whole connection, on a
/// phone and on a web page the server itself had served.
@CodenameOneTest
public class DefaultServerJourneyTest {
    private static final String[] REMEMBERED = {"office.server.api", "office.server.ws", "office.server.name"};
    private static HttpServer fake;
    private static final List<String> ASKED = Collections.synchronizedList(new ArrayList<String>());

    @BeforeAll
    public static void start() throws Exception {
        fake = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        fake.createContext("/", ex -> {
            ASKED.add(ex.getRequestURI().getPath());
            byte[] body = "{\"name\":\"Quantum Office\",\"api\":\"/\",\"ws\":\"/ws/doc\"}".getBytes("UTF-8");
            boolean discovery = "/.well-known/cn1-office".equals(ex.getRequestURI().getPath());
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(discovery ? 200 : 404, discovery ? body.length : -1);
            if (discovery) {
                try (OutputStream out = ex.getResponseBody()) {
                    out.write(body);
                }
            }
            ex.close();
        });
        fake.start();
        OfficeScreensTest.installTheme();
    }

    @AfterAll
    public static void stop() throws Exception {
        forget();
        UserInput.onEdt(() -> {
            CN.setProperty(OfficeServer.HOSTED_PROPERTY, null);
            com.codename1.ui.Toolbar.setGlobalToolbar(false);
        });
        OfficeScreensTest.restoreMode();
        fake.stop(0);
    }

    private static void forget() {
        UserInput.onEdt(() -> {
            for (String k : REMEMBERED) {
                Preferences.delete(k);
            }
        });
    }

    @Test
    public void theAppConnectsToItsDefaultServerAndOffersItAsServer() throws Exception {
        // nothing answering: the app is as it was, with no dialog to dismiss
        // a socket closed again; a JDK HttpServer stopped without starting keeps listening,
        // which is a server that never answers rather than none at all
        java.net.ServerSocket closed = new java.net.ServerSocket(0, 0, java.net.InetAddress.getByName("127.0.0.1"));
        int nobody = closed.getLocalPort();
        closed.close();
        forget();
        launch("http://127.0.0.1:" + nobody);
        UserInput.settle();
        assertEquals("Connect to server", placeText());
        UserInput.onEdt(() -> assertFalse(CN.getCurrentForm() instanceof Dialog,
                "an unreachable default server must not interrupt anyone"));

        // the default server answering: connected without being asked, and named Server, with
        // what it takes to reach it said as the clouds say it: nobody is signed in yet
        forget();
        ASKED.clear();
        launch("http://127.0.0.1:" + fake.getAddress().getPort());
        long until = System.currentTimeMillis() + 10000;
        while (!"Server (sign in)".equals(placeText()) && System.currentTimeMillis() < until) {
            Thread.sleep(100);
        }
        assertEquals("Server (sign in)", placeText(), "the default server is a place of its own");
        assertTrue(ASKED.contains("/.well-known/cn1-office"), "the app asked the default server: " + ASKED);

        // choosing it asks only for the sign-in, not for a server's address: on a page of its
        // own, which a phone's keyboard does not squash as it did the dialog
        int[] at = UserInput.centre(UserInput.byName("place.server"));
        UserInput.click(at[0], at[1]);
        final Form[] page = new Form[1];
        until = System.currentTimeMillis() + 5000;
        while (page[0] == null && System.currentTimeMillis() < until) {
            UserInput.onEdt(() -> {
                Form f = CN.getCurrentForm();
                page[0] = f != null && !(f instanceof Dialog) && "Sign in".equals(f.getTitle()) ? f : null;
            });
            Thread.sleep(100);
        }
        assertNotNull(page[0], "choosing Server opens the sign-in");
        assertNotNull(UserInput.byName("account.email"), "the sign-in asks for the account");
        assertNotNull(UserInput.byName("account.password"));
        // Back leaves it, as the dialog's Cancel did
        UserInput.onEdt(() -> page[0].getBackCommand().actionPerformed(new com.codename1.ui.events.ActionEvent(null)));
        UserInput.settle();
        UserInput.onEdt(() -> assertNotSame(page[0], CN.getCurrentForm(), "Back stayed on the sign-in"));
    }

    @Test
    public void anOrganizationsServerKeepsItsOwnName() {
        UserInput.onEdt(() -> {
            Preferences.set("office.server.api", "https://office.example.com/");
            Preferences.set("office.server.name", "Acme Office");
            assertEquals("Acme Office", OfficeApp.serverPlaceName());
            Preferences.set("office.server.name", "Quantum Office");
            assertEquals("Server", OfficeApp.serverPlaceName());
        });
        forget();
        UserInput.onEdt(() -> assertEquals("Connect to server", OfficeApp.serverPlaceName()));
    }

    private static void launch(final String server) {
        UserInput.onEdt(() -> {
            CN.setProperty(OfficeServer.HOSTED_PROPERTY, server);
            OfficeApp app = new OfficeApp();
            app.init(null);
            app.start();
        });
        UserInput.settle();
    }

    private static String placeText() {
        final Component c = UserInput.byName("place.server");
        final String[] s = new String[1];
        UserInput.onEdt(() -> s[0] = c instanceof Button ? ((Button) c).getText() : null);
        return s[0];
    }
}
