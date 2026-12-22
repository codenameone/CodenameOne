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

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.art.ArtView;
import com.codename1.art.ShapeNode;
import com.codename1.presentation.ShapeElement;
import com.codename1.presentation.SlideView;
import com.codename1.presentation.TextFrame;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.accessibility.AccessibilityAction;
import com.codename1.ui.accessibility.AccessibilityAssertions;
import com.codename1.ui.accessibility.AccessibilityIssue;
import com.codename1.ui.accessibility.AccessibilityManager;
import com.codename1.ui.accessibility.AccessibilityNodeSnapshot;
import com.codename1.ui.accessibility.AccessibilityRole;
import com.codename1.ui.accessibility.AccessibilityTreeSnapshot;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import com.codename1.wordprocessing.TextStyle;
import com.codenameone.office.edit.ChartGrid;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.OfficeScreensTest;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What VoiceOver and TalkBack are handed, screen by screen, in the real app: the home screen
/// and each editor, opened as a person opens them. Every control must say what it is -- a
/// button read as "button" and nothing else cannot be used without sight -- and the content
/// of a document must be in the tree, not only painted.
@CodenameOneTest
public class ScreenReaderJourneyTest {
    private static OfficeApp app;

    @BeforeAll
    public static void start() throws Exception {
        OfficeScreensTest.installTheme();
        UserInput.onEdt(() -> {
            app = new OfficeApp();
            app.init(null);
            app.start();
        });
        UserInput.settle();
    }

    @AfterAll
    public static void restore() throws Exception {
        UserInput.onEdt(() -> com.codename1.ui.Toolbar.setGlobalToolbar(false));
        OfficeScreensTest.restoreMode();
    }

    @Test
    public void everyScreenSaysWhatEachControlIs() {
        List<String> wrong = new ArrayList<String>();
        sweep("home", wrong);
        for (PartKind kind : new PartKind[] {PartKind.DOCUMENT, PartKind.SHEET, PartKind.DECK, PartKind.DRAWING}) {
            open(kind, "Read aloud " + kind.name());
            sweep(kind.name(), wrong);
        }
        assertTrue(wrong.isEmpty(), wrong.size() + " problems:\n" + String.join("\n", wrong));
    }

    @Test
    public void aDocumentIsReadParagraphByParagraph() {
        open(PartKind.DOCUMENT, "Minutes");
        final DocumentView v = UserInput.byType(DocumentView.class);
        assertNotNull(v, "the document editor is shown");
        UserInput.onEdt(() -> {
            String first = null;
            for (int i = 0; i < v.getModel().size() && first == null; i++) {
                if (v.getModel().getBlock(i) instanceof Paragraph) {
                    first = ((Paragraph) v.getModel().getBlock(i)).id;
                }
            }
            v.getModel().insertText(new TextPosition(first, 0), "Budget approved for the next quarter", null);
        });
        UserInput.settle();
        AccessibilityTreeSnapshot tree = tree();
        boolean read = false;
        for (AccessibilityNodeSnapshot n : tree.getNodes().values()) {
            read |= n.getLabel() != null && n.getLabel().startsWith("Budget approved for the next quarter");
        }
        assertTrue(read, "what was typed is read: " + tree.toJson());
    }

    @Test
    public void aSheetIsReadCellByCell() {
        open(PartKind.SHEET, "Budget");
        final ChartGrid g = UserInput.byType(ChartGrid.class);
        assertNotNull(g, "the sheet editor is shown");
        // through the model, as an edit from another device arrives
        UserInput.onEdt(() -> g.getSheet().setCellValue(2, 1, "Revenue 4200"));
        UserInput.settle();
        AccessibilityTreeSnapshot tree = tree();
        AccessibilityNodeSnapshot cell = null;
        for (AccessibilityNodeSnapshot n : tree.getNodes().values()) {
            if (n.getRole() == AccessibilityRole.CELL && "Revenue 4200".equals(n.getValue())) {
                cell = n;
            }
        }
        assertNotNull(cell, "the cell is read by what is in it: " + tree.toJson());
        assertEquals("B3", cell.getLabel(), "named as the sheet writes it, by its column and numbered row");
        assertNotNull(cell.getCollectionItemInfo(), "and says where it is");
        assertTrue(cell.getCollectionItemInfo().getColumnIndex() == 1,
                "in its column: " + cell.getLabel() + " at " + cell.getCollectionItemInfo().getColumnIndex());
    }

    @Test
    public void aDeckIsReadSlideBySlide() {
        open(PartKind.DECK, "Pitch");
        final SlideView v = UserInput.byType(SlideView.class);
        assertNotNull(v, "the slide editor is shown");
        UserInput.onEdt(() -> {
            v.getModel().addElement(0, ShapeElement.textBox("said", 80, 300, 600, 80,
                    TextFrame.of("said", "Revenue doubled this year", TextStyle.DEFAULT, Paragraph.LEFT)));
            v.getModel().addSlide(1);
        });
        UserInput.settle();
        AccessibilityTreeSnapshot tree = tree();
        boolean slide = false;
        boolean said = false;
        int thumbnails = 0;
        for (AccessibilityNodeSnapshot n : tree.getNodes().values()) {
            String l = n.getLabel() == null ? "" : n.getLabel();
            slide |= l.startsWith("Slide 1 of 2") && n.getRole() != AccessibilityRole.LIST_ITEM;
            said |= l.equals("Revenue doubled this year");
            thumbnails += l.startsWith("Slide ") && n.getRole() == AccessibilityRole.LIST_ITEM ? 1 : 0;
        }
        assertTrue(slide, "the slide being edited is named: " + tree.toJson());
        assertTrue(said, "what is on it is read: " + tree.toJson());
        assertTrue(thumbnails == 2, "each slide is a thumbnail to choose: " + tree.toJson());
    }

    @Test
    public void aDrawingIsReadShapeByShape() {
        open(PartKind.DRAWING, "Sketch");
        final ArtView v = UserInput.byType(ArtView.class);
        assertNotNull(v, "the drawing editor is shown");
        UserInput.onEdt(() -> {
            ShapeNode logo = ShapeNode.rect(100, 100, 200, 120, 0);
            logo.setName("Logo");
            v.getModel().add(logo);
        });
        UserInput.settle();
        AccessibilityTreeSnapshot tree = tree();
        // the drawing's own node for it, not a row that names it elsewhere on the screen
        AccessibilityNodeSnapshot logo = null;
        StringBuilder named = new StringBuilder();
        for (AccessibilityNodeSnapshot n : tree.getNodes().values()) {
            if ("Logo".equals(n.getLabel())) {
                named.append(n.getRole()).append(' ').append(n.getComponent() == null ? null
                        : n.getComponent().getClass().getName()).append(" key=").append(n.getVirtualKey())
                        .append(" activate=").append(n.getAction(AccessibilityAction.ACTIVATE) != null).append("; ");
                if (n.getComponent() == v && n.getVirtualKey() != null) {
                    logo = n;
                }
            }
        }
        assertNotNull(logo, "a shape is read by its name where it is drawn: " + named + tree.toJson());
        assertNotNull(logo.getAction(AccessibilityAction.ACTIVATE), "and can be picked: " + named);

        final AccessibilityAction pick = logo.getAction(AccessibilityAction.ACTIVATE);
        UserInput.onEdt(() -> pick.perform(v, null));
        UserInput.settle();
        // the inspector's field for that name: what it is, then what it holds -- it was read as
        // "Logo, text field" and nothing said that it was the name
        AccessibilityNodeSnapshot field = null;
        StringBuilder fields = new StringBuilder();
        for (AccessibilityNodeSnapshot n : tree().getNodes().values()) {
            if (n.getRole() == AccessibilityRole.TEXT_FIELD) {
                fields.append(n.getLabel()).append('=').append(n.getValue()).append("; ");
                if ("Logo".equals(n.getValue())) {
                    field = n;
                }
            }
        }
        assertNotNull(field, "the name field reads what it holds as its value: " + fields);
        assertEquals("Name", field.getLabel(), "and is called by what it is: " + fields);
    }

    private static void open(PartKind kind, String title) {
        Form was = Display.getInstance().getCurrent();
        UserInput.onEdt(() -> app.open(null, new OfficeFile(kind, title)));
        UserInput.settle();
        assertTrue(Display.getInstance().getCurrent() != was, "the " + kind + " window is shown");
    }

    private static AccessibilityTreeSnapshot tree() {
        final AccessibilityTreeSnapshot[] out = new AccessibilityTreeSnapshot[1];
        UserInput.onEdt(() -> out[0] = AccessibilityManager.getInstance()
                .getSnapshot(Display.getInstance().getCurrent()));
        return out[0];
    }

    // A control with a size of its own and no area on screen lies outside a view that scrolls,
    // which a screen reader scrolls to; one with no size, or squeezed out of a view that does
    // not scroll, has nowhere to be.
    private static boolean scrolledAway(Component c) {
        if (c.getWidth() <= 0 || c.getHeight() <= 0) {
            return false;
        }
        for (Container p = c.getParent(); p != null; p = p.getParent()) {
            if (p.isScrollableX() || p.isScrollableY()) {
                return true;
            }
        }
        return false;
    }

    private static void sweep(String screen, List<String> wrong) {
        AccessibilityTreeSnapshot tree = tree();
        for (AccessibilityIssue issue : AccessibilityAssertions.audit(tree)) {
            if (issue.getSeverity() == AccessibilityIssue.Severity.ERROR) {
                wrong.add(screen + ": " + issue + " on " + what(tree.getNode(issue.getNodeId())));
            }
        }
        for (AccessibilityNodeSnapshot n : tree.getNodes().values()) {
            boolean control = n.isFocusable() || n.getAction(AccessibilityAction.ACTIVATE) != null
                    || n.getRole() == AccessibilityRole.BUTTON;
            if (control && blank(n.getLabel()) && blank(n.getValue())) {
                wrong.add(screen + ": a " + n.getRole() + " with no name: " + what(n));
            }
            // A control with no area is one a device does not report at all: the home screen's
            // cards were buttons of no height, out of TalkBack's reach, while every check here
            // was green.
            if (control && n.getComponent() != null && !(n.getComponent() instanceof Form)
                    && (n.getBounds() == null || n.getBounds().getWidth() <= 0 || n.getBounds().getHeight() <= 0)
                    && !scrolledAway(n.getComponent())) {
                wrong.add(screen + ": a " + n.getRole() + " with no area: " + what(n));
            }
        }
    }

    private static String what(AccessibilityNodeSnapshot n) {
        if (n == null) {
            return "?";
        }
        Component c = n.getComponent();
        String icon = c instanceof com.codename1.ui.Label && ((com.codename1.ui.Label) c).getIcon() != null
                ? " icon" : "";
        return (c == null ? "virtual " + n.getVirtualKey() : UserInput.describe(c) + icon) + " at " + n.getBounds();
    }

    private static boolean blank(String s) {
        return s == null || s.trim().length() == 0;
    }
}
