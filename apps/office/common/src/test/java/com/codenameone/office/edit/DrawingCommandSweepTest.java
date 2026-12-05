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
package com.codenameone.office.edit;

import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.HostCommands;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// Runs every command a drawing registers and fails on one that throws, or that neither
/// reaches the host nor says anything. The drawing editor carries its own tool bar and
/// registers no commands of its own, so what a drawing has is the host's: file, export,
/// protection and the account screens. This pins that, so a command added to the drawing
/// editor later must also be swept (or the assertion below is updated with it).
@CodenameOneTest
public class DrawingCommandSweepTest {
    /// Commands that open a window of their own and wait for a person, or reach a server;
    /// their screens are tested where they live.
    private static final Set<String> SKIPPED = new HashSet<String>(Arrays.asList(
            "tools.search", "tools.macros", "file.apiKeys", "file.groups", "file.joinGroup", "file.label",
            "file.audit", "file.serverSettings", "file.approvals", "file.submit", "file.startApproval",
            // switches the app's theme for every test that follows
            "view.darkMode",
            // starts a recording that outlives the test; DocCommandsTest records
            "tools.recordMacro"));

    private final List<String> told = new ArrayList<String>();

    @AfterEach
    public void reset() {
        Ask.setAnswers(null);
    }

    @Test
    @org.junit.jupiter.api.Timeout(value = 60, threadMode = org.junit.jupiter.api.Timeout.ThreadMode.SEPARATE_THREAD)
    public void everyCommandDoesSomething() throws Throwable {
        DocCommandsTest.onEdt(this::sweep);
    }

    private void sweep() throws Exception {
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                return "Copy";
            }

            @Override
            public int choice(String title, String[] labels) {
                return 0;
            }

            @Override
            public void told(String title, String text) {
                told.add(title + ": " + text);
            }
        });
        PartEditor ed = PartEditors.open(PartKind.DRAWING, PartKind.DRAWING.empty());
        ToolStrips strips = new ToolStrips(ed);
        strips.build(ed::undo, ed::redo, k -> { });
        assertNull(strips.getCommands(), "a drawing registers no editor commands, only the host's");
        List<String> log = new ArrayList<String>();
        CommandSet set = new CommandSet();
        HostCommands.register(set, PartKind.DRAWING, new RecordingHost(log));
        List<String> dead = new ArrayList<String>();
        int swept = 0;
        for (OfficeCommand c : set.all()) {
            String id = c.getId();
            if (SKIPPED.contains(id)) {
                continue;
            }
            if (!c.isEnabled()) {
                dead.add(id + " is disabled: " + c.getDisabledReason());
                continue;
            }
            log.clear();
            told.clear();
            String err;
            try {
                err = set.run(id, null);
            } catch (RuntimeException e) {
                dead.add(id + " threw " + e);
                continue;
            }
            swept++;
            if (log.isEmpty() && told.isEmpty()) {
                dead.add(id + " did nothing" + (err == null ? "" : ": " + err));
            }
        }
        assertTrue(swept >= 10, "swept " + swept);
        for (String ext : new String[] {"svg", "png", "psd"}) {
            assertTrue(set.get(HostCommands.exportId(ext)) != null, "no export command for " + ext);
        }
        System.out.println("swept " + swept + " drawing commands");
        if (!dead.isEmpty()) {
            fail(dead.size() + " commands:\n" + String.join("\n", dead));
        }
    }
}
