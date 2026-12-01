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
import com.codename1.wordprocessing.DocTheme;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DrawingShape;
import com.codename1.wordprocessing.Inline;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The Design tab's document formatting and the WordArt transform.
@CodenameOneTest
public class DocThemesTest {
    @AfterEach
    public void reset() {
        Ask.setAnswers(null);
        Preferences.delete(PartKind.DEFAULT_THEME_KEY);
    }

    private static DrawingShape shape(Document d) {
        for (int b = 0; b < d.size(); b++) {
            if (d.get(b) instanceof Paragraph) {
                Paragraph p = (Paragraph) d.get(b);
                for (int i = 0; i < p.text.length(); i++) {
                    Inline o = p.text.objectAt(i);
                    if (o instanceof Picture && ((Picture) o).shape != null) {
                        return ((Picture) o).shape;
                    }
                }
            }
        }
        return null;
    }

    @Test
    public void themeCommandsRestyleAndSetTheDefault() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            assertNull(d.run("insert.shape", "Rectangle") == null ? null : d.run("insert.shape", "rect"));
            assertNull(d.run("design.theme", "Ion"));
            Document doc = d.view.getModel().getDocument();
            assertEquals("Ion", doc.theme.name);
            assertNotNull(shape(doc));
            assertEquals(DocTheme.preset("Ion").color(DocTheme.ACCENT1), shape(doc).fill);
            assertNull(d.run("design.themeColors", "Facet"));
            assertEquals(0x90c226, d.view.getModel().getDocument().theme.color(DocTheme.ACCENT1));
            assertNull(d.run("design.themeFonts", "Georgia / Arial"));
            assertEquals("Arial", d.view.getModel().getDocument().theme.minorFont);
            assertNull(d.run("design.styleSet", "Elegant"));
            assertNull(d.run("design.paragraphSpacing", "Double"));
            assertNull(d.run("design.effects", "Intense"));
            doc = d.view.getModel().getDocument();
            assertEquals("Elegant", doc.theme.styleSet);
            assertEquals("Double", doc.theme.spacing);
            assertTrue(shape(doc).shadow);
            assertTrue(d.run("design.theme", "Nope") != null);
            assertNull(d.run("design.setDefault", "yes"));
            Document fresh = Document.read(new ByteArrayInputStream(PartKind.DOCUMENT.empty()),
                    Document.Format.NATIVE);
            assertEquals(doc.theme, fresh.theme);
        });
    }

    @Test
    public void transformBendsShapeText() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            assertNull(d.run("insert.shape", "Rectangle") == null ? null : d.run("insert.shape", "rect"));
            assertNull(d.run("wordArt.transform", DrawingShape.WAVE));
            assertEquals(DrawingShape.WAVE, shape(d.view.getModel().getDocument()).warp);
            assertTrue(d.run("wordArt.transform", "spiral") != null);
        });
    }

    private static String shapeLink(Document doc) {
        for (int k = 0; k < doc.size(); k++) {
            Object b = doc.get(k);
            if (b instanceof Paragraph) {
                com.codename1.wordprocessing.RichText t = ((Paragraph) b).text;
                for (int i = 0; i < t.length(); i++) {
                    if (t.objectAt(i) instanceof Picture) {
                        return t.styleAt(i).link;
                    }
                }
            }
        }
        return "missing";
    }

    private static int drawings(com.codename1.wordprocessing.Document doc) {
        int n = 0;
        for (com.codename1.wordprocessing.Paragraph p : DocWalk.paragraphs(doc)) {
            for (int i = 0; i < p.text.length(); i++) {
                if (p.text.objectAt(i) instanceof com.codename1.wordprocessing.Picture) {
                    n++;
                }
            }
        }
        return n;
    }

    @Test
    public void selectObjectsGroupsAndUngroups() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            assertNull(d.run("insert.shape", "rect"));
            assertNull(d.run("insert.shape", "ellipse"));
            assertEquals(2, drawings(d.view.getModel().getDocument()));
            assertNotNull(d.run("arrange.group", "group"), "nothing is selected yet");
            assertNull(d.run("select.objects", null));
            assertEquals(2, d.view.getSelectedObjects().size());
            assertNull(d.run("arrange.group", "group"));
            assertEquals(1, drawings(d.view.getModel().getDocument()));
            assertTrue(shape(d.view.getModel().getDocument()).graphic.isGroup());
            assertNull(d.run("arrange.group", "ungroup"));
            assertEquals(2, drawings(d.view.getModel().getDocument()));
        });
    }

    @Test
    public void shapeLinkSetsAndClearsTheHyperlink() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            assertNull(d.run("insert.shape", "Rectangle") == null ? null : d.run("insert.shape", "rect"));
            assertNull(d.run("shape.link", "https://example.com/x"));
            assertEquals("https://example.com/x", shapeLink(d.view.getModel().getDocument()));
            assertNotNull(shape(d.view.getModel().getDocument()));
            assertNull(d.run("shape.link", "none"));
            String cleared = shapeLink(d.view.getModel().getDocument());
            assertTrue(cleared == null || cleared.length() == 0);
            assertNull(d.run("insert.object", "Spreadsheet"));
            assertNull(d.run("insert.object", "document"));
            assertEquals("[SHEET, DOCUMENT]", d.inserted.toString());
            assertNotNull(d.run("insert.object", "Hologram"));
        });
    }
}
