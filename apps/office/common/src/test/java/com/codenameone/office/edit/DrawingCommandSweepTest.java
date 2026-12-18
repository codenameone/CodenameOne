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
import com.codename1.art.ArtEditor;
import com.codename1.art.ArtModel;
import com.codename1.art.ArtNode;
import com.codename1.art.ShapeNode;
import com.codename1.art.SolidPaint;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// Runs every command a drawing registers -- the drawing editor's own and the host's -- and
/// fails on one that throws, or that changes nothing a person sees (the document, the
/// selection, the tool, the zoom, the colours, the panels), reaches no host and says nothing.
/// Each command runs on a fresh drawing of three shapes with one selected.
@CodenameOneTest
public class DrawingCommandSweepTest {
    /// Commands that open a window of their own and wait for a person, or reach a server;
    /// their screens are tested where they live.
    private static final Set<String> SKIPPED = new HashSet<String>(Arrays.asList(
            "tools.search", "tools.macros", "file.apiKeys", "file.groups", "file.joinGroup", "file.label",
            "file.audit", "file.serverSettings", "file.administration", "file.approvals", "file.submit", "file.startApproval",
            // signed-in only, and a biometric prompt: AccountDeletionTest and IdentityGateTest
            "file.signOut", "file.deleteAccount", "file.privacyMode",
            // print to the machine's real printer on the JavaSE port: a test never prints
            "file.print", "file.printMarkup",
            // switches the app's theme for every test that follows
            "view.darkMode",
            // starts a recording that outlives the test; DocCommandsTest records
            "tools.recordMacro",
            // opens the platform file picker; insertImageTakesAFile drives its file argument
            "art.insertImage"));

    private final List<String> told = new ArrayList<String>();

    @AfterEach
    public void reset() {
        Ask.setAnswers(null);
        // view.format remembers the open pane, which the next editor would restore
        com.codename1.io.Preferences.set("office.draw.inspector", "");
    }

    private static final class Fixture {
        PartEditors.DrawingEditor ed;
        ArtEditor art;
        ArtModel model;
        CommandSet set;
        ToolStrips strips;
        List<String> log = new ArrayList<String>();
        ArtNode bottom;
        ArtNode middle;
        ArtNode top;
    }

    private static Fixture fixture(Form f) throws Exception {
        Fixture x = new Fixture();
        PartEditors.DrawingEditor ed = (PartEditors.DrawingEditor) PartEditors.open(PartKind.DRAWING,
                PartKind.DRAWING.empty());
        x.ed = ed;
        x.art = ed.getEditor();
        x.model = ed.getModel();
        x.strips = new ToolStrips(ed);
        x.strips.build(ed::undo, ed::redo, k -> x.log.add(k.name()));
        x.set = x.strips.getCommands();
        HostCommands.register(x.set, PartKind.DRAWING, new RecordingHost(x.log));
        f.removeAll();
        f.add(BorderLayout.CENTER, x.art);
        f.revalidate();
        x.bottom = shape(x.model, 10, 10);
        x.middle = shape(x.model, 80, 60);
        x.top = shape(x.model, 200, 30);
        x.model.select(x.top, false);
        return x;
    }

    private static ArtNode shape(ArtModel model, double x, double y) {
        model.clearSelection();
        ShapeNode s = ShapeNode.rect(x, y, 40, 30, 0).fill(new SolidPaint(0xff1e88e5));
        model.add(s);
        return s;
    }

    /// What a command needs first so that running it can show.
    private static void prepare(Fixture x, String id) {
        if (id.startsWith("comment.") && !com.codenameone.office.ui.CommentCommands.INSERT.equals(id)) {
            // replying, resolving and deleting need a thread at the selection
            CommentStores.of(x.ed).add("Check this shape");
        }
        if ("art.select".equals(id) || "art.brush".equals(id)) {
            x.art.setTool(ArtEditor.TOOL_PAN);
        } else if ("edit.undo".equals(id)) {
            x.set.run("art.duplicate", null);
        } else if ("edit.redo".equals(id)) {
            x.set.run("art.duplicate", null);
            x.model.undo();
        } else if ("edit.repeat".equals(id)) {
            x.set.run("art.duplicate", null);
        } else if ("art.front".equals(id) || "art.forward".equals(id)) {
            x.model.select(x.bottom, false);
        } else if ("art.selectAll".equals(id)) {
            x.model.clearSelection();
        } else if (id.startsWith("art.align") || "art.group".equals(id)) {
            x.model.select(x.bottom, false);
            x.model.select(x.top, true);
        } else if (id.startsWith("art.distribute")) {
            x.model.select(x.bottom, false);
            x.model.select(x.middle, true);
            x.model.select(x.top, true);
        } else if ("art.ungroup".equals(id)) {
            x.model.select(x.bottom, false);
            x.model.select(x.top, true);
            x.set.run("art.group", null);
        }
    }

    // everything a command can change that a person would see
    private static List<Object> fingerprint(Fixture x) throws Exception {
        List<Object> l = new ArrayList<Object>();
        l.add((com.codenameone.office.ui.FindBar.current() == null ? "-" : "find"));
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        x.art.exportNative(out);
        l.add(Arrays.toString(out.toByteArray()));
        List<String> sel = new ArrayList<String>();
        for (ArtNode n : x.model.getSelection()) {
            sel.add(n.getId());
        }
        l.add(sel);
        l.add(x.art.getTool());
        l.add(x.art.getView().getZoom());
        l.add(x.art.getFillColor() + "|" + x.art.getStrokeColor());
        boolean shown = false;
        for (com.codename1.ui.Component c = x.art.getLayersPanel(); c != null; c = c.getParent()) {
            shown |= c == x.art;
        }
        l.add(shown);
        // the Format pane takes the place of the editor's own Properties list while it shows
        l.add(x.art.getInspector().isHidden());
        return l;
    }

    @Test
    @org.junit.jupiter.api.Timeout(value = 120, threadMode = org.junit.jupiter.api.Timeout.ThreadMode.SEPARATE_THREAD)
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
                return labels.length - 1;
            }

            @Override
            public void told(String title, String text) {
                told.add(title + ": " + text);
            }
        });
        Form f = new Form("drawing", new BorderLayout());
        f.show();
        Fixture first = fixture(f);
        List<String> ids = new ArrayList<String>();
        int drawing = 0;
        for (OfficeCommand c : first.set.all()) {
            ids.add(c.getId());
            if (c.getId().startsWith("art.")) {
                drawing++;
            }
        }
        assertTrue(drawing >= 40, "the drawing registers only " + drawing + " commands of its own");
        for (String ext : new String[] {"svg", "png", "psd"}) {
            assertTrue(first.set.get(HostCommands.exportId(ext)) != null, "no export command for " + ext);
        }
        List<String> dead = new ArrayList<String>();
        int swept = 0;
        for (String id : ids) {
            if (SKIPPED.contains(id)) {
                continue;
            }
            Fixture x = fixture(f);
            prepare(x, id);
            OfficeCommand c = x.set.get(id);
            if (!c.isEnabled()) {
                dead.add(id + " is disabled: " + c.getDisabledReason());
                continue;
            }
if (com.codenameone.office.ui.FindBar.current() != null) {
                com.codenameone.office.ui.FindBar.current().close();
            }
            List<Object> before = fingerprint(x);
            boolean wasOn = c.isOn();
            boolean paneWas = x.set.get(com.codenameone.office.ui.CommentCommands.VIEW).isOn();
            x.log.clear();
            told.clear();
            String err;
            try {
                err = x.set.run(id, null);
            } catch (RuntimeException e) {
                dead.add(id + " threw " + e);
                continue;
            }
            swept++;
            if (x.log.isEmpty() && told.isEmpty() && before.equals(fingerprint(x)) && wasOn == c.isOn()
                    && paneWas == x.set.get(com.codenameone.office.ui.CommentCommands.VIEW).isOn()) {
                dead.add(id + " did nothing" + (err == null ? "" : ": " + err));
            }
        }
        System.out.println("swept " + swept + " drawing commands");
        if (!dead.isEmpty()) {
            fail(dead.size() + " commands:\n" + String.join("\n", dead));
        }
    }

    @Test
    public void insertImageTakesAFile() throws Exception {
        Form f = new Form("Drawing", new BorderLayout());
        f.show();
        Fixture x = fixture(f);
        com.codename1.ui.Image img = com.codename1.ui.Image.createImage(30, 20, 0xff2f6bff);
        java.io.OutputStream o = com.codename1.io.Storage.getInstance().createOutputStream("sweep-art.png");
        com.codename1.ui.util.ImageIO.getImageIO().save(img, o, com.codename1.ui.util.ImageIO.FORMAT_PNG, 1);
        o.close();
        int before = x.model.getDocument().getRoot().getChildren().size();
        org.junit.jupiter.api.Assertions.assertNull(x.set.run("art.insertImage", "sweep-art.png"));
        assertTrue(x.model.getSelected() instanceof com.codename1.art.RasterNode, "the picture is selected");
        assertTrue(x.model.getDocument().getRoot().getChildren().size() == before + 1, "one layer added");
        assertTrue(x.set.run("art.insertImage", "no-such-picture.png") != null, "a missing file is said");
        x.model.undo();
        assertTrue(x.model.getDocument().getRoot().getChildren().size() == before, "undo removes it");
    }
}
