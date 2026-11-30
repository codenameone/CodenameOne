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
package com.codenameone.office.model;

import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.edit.Embeds;
import com.codenameone.office.edit.PartEditor;
import com.codenameone.office.edit.PartEditors;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.EmbeddedComponent;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@CodenameOneTest
public class OfficeFileTest {
    @Test
    public void roundTripsRootAndEmbeddedParts() throws Exception {
        OfficeFile f = new OfficeFile(PartKind.DOCUMENT, "Report");
        OfficeFile.Part sheet = f.addPart(PartKind.SHEET, null);
        OfficeFile.Part art = f.addPart(PartKind.DRAWING, null);
        OfficeFile back = OfficeFile.read(f.toBytes());
        assertEquals("Report", back.getTitle());
        assertEquals(PartKind.DOCUMENT, back.getRoot().getKind());
        assertEquals(3, back.getParts().size());
        assertEquals(PartKind.SHEET, back.getPart(sheet.getId()).getKind());
        assertArrayEquals(art.getData(), back.getPart(art.getId()).getData());
        // ids issued after a reload never collide with the stored ones
        OfficeFile.Part next = back.addPart(PartKind.DECK, null);
        assertNull(f.getPart(next.getId()));
        back.removePart("root");
        assertNotNull(back.getRoot());
    }

    @Test
    public void everyKindOpensAndSavesInItsEditor() throws Exception {
        for (PartKind k : PartKind.values()) {
            PartEditor e = PartEditors.open(k, k.empty());
            assertEquals(k, e.getKind());
            assertNotNull(e.getComponent());
            PartEditors.open(k, e.save());
        }
    }

    @Test
    public void embedsAPartInADocumentAndADeck() throws Exception {
        OfficeFile f = new OfficeFile(PartKind.DOCUMENT, "Embeds");
        Embeds.bind(f);
        try {
            PartEditor doc = PartEditors.open(PartKind.DOCUMENT, f.getRoot().getData());
            assertTrue(doc.embed(PartKind.SHEET));
            assertEquals(2, f.getParts().size());
            OfficeFile.Part sheet = f.getParts().get(1);
            assertEquals(PartKind.SHEET, sheet.getKind());
            f.setPartData("root", doc.save());
            // the saved document refers to the part by id, and survives a reload
            OfficeFile back = OfficeFile.read(f.toBytes());
            Document reread = Document.read(new ByteArrayInputStream(back.getRoot().getData()),
                    Document.Format.NATIVE);
            assertEquals(sheet.getId(), embeddedState(reread), "document stores the part reference");
            PartEditor deck = PartEditors.open(PartKind.DECK, PartKind.DECK.empty());
            assertTrue(deck.embed(PartKind.DRAWING));
            assertEquals(3, f.getParts().size());
            assertTrue(PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty()).embed(PartKind.DECK));
            assertEquals(4, f.getParts().size());
            assertFalse(PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty()).embed(PartKind.SHEET));
        } finally {
            Embeds.bind(null);
        }
    }

    private static String embeddedState(Document d) {
        for (Block b : d.blocks) {
            if (b instanceof Paragraph) {
                RichText t = ((Paragraph) b).text;
                for (int i = 0; i < t.runCount(); i++) {
                    Object o = t.runObject(i);
                    if (o instanceof EmbeddedComponent) {
                        return ((EmbeddedComponent) o).state;
                    }
                }
            }
        }
        return null;
    }

    @Test
    public void rejectsWhatIsNotAnOfficeFile() {
        assertThrows(java.io.IOException.class, () -> OfficeFile.read(new byte[] {1, 2, 3}));
    }
}
