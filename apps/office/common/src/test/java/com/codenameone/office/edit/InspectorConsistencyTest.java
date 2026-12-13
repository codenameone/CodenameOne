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

import com.codename1.io.Preferences;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.EditorShell;
import com.codenameone.office.ui.InspectorPane;
import com.codenameone.office.ui.InspectorSection;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Docs, Sheets, Slides and Draw are one app: each docks the same inspector, opened by the
/// same Format command and the same shortcut, built from the same shared components.
@CodenameOneTest
public class InspectorConsistencyTest {
    private static final PartKind[] KINDS = {PartKind.DOCUMENT, PartKind.SHEET, PartKind.DECK, PartKind.DRAWING};

    @Test
    public void everyEditorExposesTheSameInspector() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        for (PartKind k : KINDS) {
            check(k);
        }
    }

    private void check(PartKind kind) throws Exception {
        for (String p : new String[] {"doc", "sheet", "deck", "draw"}) {
            Preferences.set("office." + p + ".inspector", "");
        }
        final PartEditor ed = PartEditors.open(kind, kind.empty());
        ToolStrips s = new ToolStrips(ed);
        List<Component> bar = s.build(ed::undo, ed::redo, x -> { });
        CommandSet set = s.getCommands();
        Form form = new Form(kind.name(), new BorderLayout());
        new EditorShell(form, kind, kind.name(), ed.getComponent(), bar, EditorShell.embedded(() -> { }));
        form.setWidth(1400);
        form.setHeight(900);
        form.show();
        settle();
        String n = kind.name();
        assertNotNull(set, n + " has commands");
        assertNotNull(set.get("view.format"), n + " has the Format command");
        assertEquals("view.format", set.boundTo(InspectorPane.TOGGLE_FORMAT), n + ": Ctrl+Alt+I toggles Format");
        assertNull(find(form, InspectorPane.class), n + ": closed until asked for");
        set.run("view.format", null);
        settle();
        InspectorPane in = (InspectorPane) find(form, InspectorPane.class);
        assertNotNull(in, n + ": Format docks the shared inspector");
        assertEquals("Format", in.getPane(), n);
        assertTrue(set.get("view.format").isOn(), n + ": the button shows the pane open");
        assertNotNull(named(in, "inspector.tabs"), n + ": the segmented header");
        assertNotNull(named(in, "inspector.body"), n + ": the scrolling body");
        assertTrue(hasSection(in), n + ": rows sit in shared collapsible sections");
        assertEquals(in.getPrefix() + ".inspector", in.getName(), n);
        set.run("view.format", null);
        settle();
        assertNull(find(form, InspectorPane.class), n + ": the same command closes it");
    }

    private static boolean hasSection(Container c) {
        for (Component k : c) {
            String name = k.getName();
            if (name != null && name.startsWith("inspector.section:") && "InspectorSection".equals(k.getUIID())) {
                return true;
            }
            if (k instanceof Container && hasSection((Container) k)) {
                return true;
            }
        }
        return false;
    }

    private static void settle() {
        Display.getInstance().callSeriallyAndWait(() -> { });
    }

    private static Component find(Container c, Class<?> type) {
        for (Component k : c) {
            if (type.isInstance(k) && k.getParent() != null) {
                return k;
            }
            if (k instanceof Container) {
                Component f = find((Container) k, type);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    private static Component named(Container c, String name) {
        for (Component k : c) {
            if (name.equals(k.getName())) {
                return k;
            }
            if (k instanceof Container) {
                Component f = named((Container) k, name);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    // keeps the shared section class referenced, so a rename breaks this test first
    static Class<?> sectionClass() {
        return InspectorSection.class;
    }
}
