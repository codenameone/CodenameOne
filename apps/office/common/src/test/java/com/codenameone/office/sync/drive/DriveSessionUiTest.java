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
package com.codenameone.office.sync.drive;

import com.codename1.collab.CollabDocument;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.storage.BlobFolder.Blob;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The Share dialog of a file on a drive: start a session, invite and remove a person,
/// join with an id, and leave.
@CodenameOneTest
public class DriveSessionUiTest {
    private static final class Recorder implements DriveSession.Access, DriveSessionUi.Opener {
        final DriveRelayTest.MemoryFolder folder = new DriveRelayTest.MemoryFolder();
        final List<String> calls = new ArrayList<String>();
        final CollabDocument doc = new CollabDocument("ra");

        @Override
        public void share(String folderId, String email) {
            calls.add("share " + email);
        }

        @Override
        public void unshare(String folderId, String email) {
            calls.add("unshare " + email);
        }

        @Override
        public DriveSession start() throws IOException {
            return new DriveSession(folder, this, "fold", DeviceIdentity.generate("alice@example.com"), doc, true);
        }

        @Override
        public boolean canJoin() {
            return true;
        }

        @Override
        public DriveSession join(String id) throws IOException {
            calls.add("join " + id);
            return new DriveSession(folder, this, id, DeviceIdentity.generate("bob@example.com"), doc, false);
        }
    }

    /// A folder that runs a poll from inside its own listing, as a timer tick that fires
    /// while a request waits would.
    private static final class Reentrant implements com.codenameone.office.storage.BlobFolder {
        final DriveRelayTest.MemoryFolder files = new DriveRelayTest.MemoryFolder();
        DriveSessionUi ui;
        int listings;

        @Override
        public List<Blob> list() {
            listings++;
            if (ui != null && listings == 1) {
                ui.poll();
            }
            return files.list();
        }

        @Override
        public byte[] read(Blob b) throws IOException {
            return files.read(b);
        }

        @Override
        public void put(String name, byte[] data) {
            files.put(name, data);
        }

        @Override
        public void delete(Blob b) {
            files.delete(b);
        }
    }

    private static Button button(Container c, String text) {
        for (Component k : c) {
            if (k instanceof Button && text.equals(((Button) k).getText())) {
                return (Button) k;
            }
            if (k instanceof Container) {
                Button b = button((Container) k, text);
                if (b != null) {
                    return b;
                }
            }
        }
        return null;
    }

    private static TextField field(Container c, String hint) {
        for (Component k : c) {
            if (k instanceof TextField && hint.equals(((TextField) k).getHint())) {
                return (TextField) k;
            }
        }
        return null;
    }

    private static String labels(Container c) {
        StringBuilder b = new StringBuilder();
        for (Component k : c) {
            if (k instanceof Label && !(k instanceof Button)) {
                b.append(((Label) k).getText()).append('\n');
            } else if (k instanceof Container) {
                b.append(labels((Container) k));
            }
        }
        return b.toString();
    }

    private static void press(Button b) {
        for (Object l : b.getListeners()) {
            if (l instanceof ActionListener) {
                ((ActionListener) l).actionPerformed(new ActionEvent(b));
            }
        }
    }

    @Test
    public void theOwnerStartsInvitesRemovesAndLeaves() {
        Recorder r = new Recorder();
        DriveSessionUi ui = new DriveSessionUi(null, r);
        Container body = new Container();
        ui.fill(body);
        press(button(body, DriveSessionUi.START));
        assertNotNull(ui.getSession());
        assertTrue(labels(body).contains("State: " + DriveSession.LIVE), labels(body));

        field(body, "E-mail").setText("bob@example.com");
        press(button(body, DriveSessionUi.INVITE));
        assertEquals("[share bob@example.com]", r.calls.toString());
        assertTrue(labels(body).contains("bob@example.com (invited)"), labels(body));

        press(button(body, DriveSessionUi.REMOVE));
        assertEquals("unshare bob@example.com", r.calls.get(1));
        assertNull(button(body, DriveSessionUi.REMOVE));

        press(button(body, DriveSessionUi.LEAVE));
        assertNull(ui.getSession());
        assertNotNull(button(body, DriveSessionUi.START));
    }

    @Test
    public void aTimerTickDuringAnExchangeDoesNotStartASecond() {
        final Reentrant folder = new Reentrant();
        final Recorder r = new Recorder();
        DriveSessionUi ui = new DriveSessionUi(null, new DriveSessionUi.Opener() {
            @Override
            public DriveSession start() throws IOException {
                return new DriveSession(folder, r, "fold", DeviceIdentity.generate("alice@example.com"), r.doc, true);
            }

            @Override
            public boolean canJoin() {
                return false;
            }

            @Override
            public DriveSession join(String id) {
                return null;
            }
        });
        Container body = new Container();
        ui.fill(body);
        assertNull(button(body, DriveSessionUi.JOIN));
        press(button(body, DriveSessionUi.START));
        folder.listings = 0;
        folder.ui = ui;
        ui.poll();
        assertEquals(1, folder.listings);
    }

    @Test
    public void aJoinerNeedsAnIdAndWaitsForTheOwner() {
        Recorder r = new Recorder();
        DriveSessionUi ui = new DriveSessionUi(null, r);
        Container body = new Container();
        ui.fill(body);
        press(button(body, DriveSessionUi.JOIN));
        assertNull(ui.getSession());
        assertTrue(labels(body).contains("Type the session id"), labels(body));

        field(body, "Session id").setText(" D|fold ");
        press(button(body, DriveSessionUi.JOIN));
        assertEquals("[join D|fold]", r.calls.toString());
        assertTrue(labels(body).contains("State: " + DriveSession.WAITING), labels(body));
        // only the owner changes who is in the session
        assertNull(button(body, DriveSessionUi.INVITE));
    }

    /// A file whose session this device started offers to rejoin it, and the running
    /// session shows the join code with the editor kind in front.
    @Test
    public void theOwnerIsOfferedToRejoinAndSeesTheJoinCode() {
        final Recorder r = new Recorder();
        final boolean[] resumed = new boolean[1];
        DriveSessionUi ui = new DriveSessionUi(null, new DriveSessionUi.Opener() {
            @Override
            public DriveSession start() throws IOException {
                return r.start();
            }

            @Override
            public boolean canJoin() {
                return false;
            }

            @Override
            public DriveSession join(String id) {
                return null;
            }

            @Override
            public String joinCode(DriveSession s) {
                return DriveSessionUi.code("DECK", s.getId());
            }

            @Override
            public boolean canResume() {
                return true;
            }

            @Override
            public void resume() {
                resumed[0] = true;
            }
        });
        Container body = new Container();
        ui.fill(body);
        press(button(body, DriveSessionUi.RESUME));
        assertTrue(resumed[0]);
        press(button(body, DriveSessionUi.START));
        assertTrue(labels(body).contains(DriveSessionUi.JOIN_CODE), labels(body));
        String shown = null;
        for (com.codename1.ui.Component c : body) {
            if (shown == null && c instanceof com.codename1.ui.TextField) {
                shown = ((com.codename1.ui.TextField) c).getText();
            }
        }
        assertEquals("DECK", DriveSessionUi.kindOf(shown));
        assertEquals(ui.getSession().getId(), DriveSessionUi.sessionId(shown));
    }
}
