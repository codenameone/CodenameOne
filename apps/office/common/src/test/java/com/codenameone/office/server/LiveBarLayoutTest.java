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

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.sync.CollabSession;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// The live bar held its status and the avatars of the people editing at its two ends; given
/// less than the width it asked for, the avatars were drawn over the status. They sat at the
/// top of the bar too, above the status they belong beside.
@CodenameOneTest
public class LiveBarLayoutTest {
    @BeforeAll
    public static void theme() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
    }

    @AfterAll
    public static void restore() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.restoreMode();
    }

    @Test
    public void theAvatarsNeverCoverTheStatus() throws Exception {
        final String[] problem = new String[1];
        CN.callSeriallyAndWait(() -> {
            Form f = new Form("doc");
            Container slot = new Container(BoxLayout.x());
            LiveEditing live = new LiveEditing(f, slot, null, new CollabSession[1]);
            Map<String, Object> peers = new HashMap<String, Object>();
            List<Object> users = new ArrayList<Object>();
            users.add("bob@office.example");
            users.add("carol@office.example");
            users.add("dave@office.example");
            peers.put("type", "peers");
            peers.put("users", users);
            live.presence(peers);
            Container bar = (Container) slot.getComponentAt(0);
            bar.setShouldCalcPreferredSize(true);
            int pw = bar.getPreferredW();
            bar.setWidth(pw - pw / 4);
            bar.setHeight(bar.getPreferredH() + 20);
            bar.layoutContainer();
            Component status = null;
            Container people = null;
            for (Component c : bar) {
                if ("LiveStatus".equals(c.getUIID())) {
                    status = c;
                } else if (c instanceof Container) {
                    people = (Container) c;
                }
            }
            if (status == null || people == null || people.getComponentCount() != 3) {
                problem[0] = "the bar holds the status and three avatars";
                return;
            }
            people.layoutContainer();
            if (status.getX() + status.getWidth() > people.getX()) {
                problem[0] = "the avatars start at " + people.getX() + " over the status, which ends at "
                        + (status.getX() + status.getWidth());
                return;
            }
            Component avatar = people.getComponentAt(0);
            int mid = people.getY() + avatar.getY() + avatar.getHeight() / 2;
            if (Math.abs(mid - bar.getHeight() / 2) > 2) {
                problem[0] = "the avatars sit at " + mid + ", not the middle of the bar, " + bar.getHeight() / 2;
            }
        });
        assertTrue(problem[0] == null, String.valueOf(problem[0]));
    }
}
