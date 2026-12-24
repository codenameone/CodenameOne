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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.Field;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Table;
import com.codename1.wordprocessing.TextPosition;
import org.junit.jupiter.api.Test;

/// The Mailings tab and the field commands, driven through their arguments.
@CodenameOneTest
public class DocMailingsTest {
    @org.junit.jupiter.api.BeforeEach
    public void answerer() {
        new DocCommandsTest().answerer();
    }

    private static String text(DocumentModel m, int block) {
        return ((Paragraph) m.getBlock(block)).text.displayText();
    }

    @Test
    public void mergesRecordsIntoACombinedDocument() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            DocumentModel m = d.view.getModel();
            assertNotNull(d.run("mailings.labels", "2"));
            assertNull(d.run("mailings.recipients", "Name,City\nAda,London\nAlan,Wilmslow"));
            assertNull(d.run("mailings.start", "letters"));
            assertNull(d.run("mailings.greetingLine", "Hello"));
            assertNull(d.run("mailings.insertField", "Town"));
            assertEquals("No column for: Town", d.run("mailings.checkErrors", "x"));
            assertNull(d.run("mailings.matchFields", "City = Town"));
            assertNull(d.run("mailings.checkErrors", "x"));
            d.run("mailings.preview", null);
            assertEquals("Hello Ada,London", text(m, 0));
            d.run("mailings.next", null);
            assertEquals("Hello Alan,Wilmslow", text(m, 0));
            d.run("mailings.previous", null);
            assertNull(d.run("mailings.findRecipient", "wilm"));
            assertNull(d.run("mailings.editRecipients", "2, Town, Manchester"));
            assertEquals("Hello Alan,Manchester", text(m, 0));
            d.run("mailings.highlightFields", null);
            assertEquals(0xd9d9d9, ((Paragraph) m.getBlock(0)).text.styleAt(0).background);
            assertNull(d.run("mailings.rules", "Name = Alan"));
            assertNull(d.run("mailings.addressBlock", null));
            assertNull(d.run("mailings.finish", "combined"));
            assertEquals(1, m.getDocument().blocks.size());
            assertTrue(text(m, 0).startsWith("Hello Ada,London"), text(m, 0));
            // over content a command line must say replace: itself, as the dialog asks
            assertTrue(d.run("mailings.labels", "2").contains("replace:"));
            assertTrue(text(m, 0).startsWith("Hello Ada,London"), "refused, nothing replaced");
            assertNotNull(d.run("mailings.start", "labels"));
            assertNull(d.run("mailings.labels", "replace:2"));
            assertTrue(m.getBlock(0) instanceof Table);
            assertNotNull(d.run("mailings.envelopes", "Ada|London"));
            assertNull(d.run("mailings.envelopes", "replace:Ada|London"));
            assertEquals(684f, m.getDocument().page.width, 0.01f);
            d.run("mailings.start", "normal");
        });
    }

    @Test
    public void fieldCommandsEditTheFieldAtTheCaret() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            DocumentModel m = d.view.getModel();
            assertNull(d.run("insert.field", "TITLE"));
            assertNull(d.run("insert.field", "PAGE"));
            String id = ((Paragraph) m.getBlock(0)).id;
            d.run("fields.previous", null);
            assertEquals(1, d.view.getCaret().offset);
            d.run("fields.previous", null);
            assertEquals(0, d.view.getCaret().offset);
            d.run("fields.toggleCode", null);
            assertTrue(text(m, 0).startsWith("{ TITLE }"), text(m, 0));
            d.run("fields.toggleCode", null);
            assertNull(d.run("fields.setCode", "AUTHOR"));
            assertEquals("AUTHOR", ((Field) ((Paragraph) m.getBlock(0)).text.objectAt(0)).instruction);
            d.run("fields.lock", null);
            assertTrue(((Field) ((Paragraph) m.getBlock(0)).text.objectAt(0)).locked);
            d.run("fields.unlock", null);
            d.run("fields.next", null);
            assertEquals(1, d.view.getCaret().offset);
            d.run("fields.unlink", null);
            assertTrue(!(((Paragraph) m.getBlock(0)).text.objectAt(1) instanceof Field));
            d.view.setCaret(new TextPosition(id, 0));
        });
    }

    @Test
    public void lettersNeedRecipientsAndEnvelopesAskBeforeReplacing() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            DocumentModel m = d.view.getModel();
            assertEquals("Choose recipients first", d.run("mailings.start", "letters"));
            assertNull(d.run("mailings.recipients", "Name\nAda"));
            assertNull(d.run("mailings.greetingLine", "Hello"));
            d.run("mailings.preview", null);
            assertNull(d.run("mailings.start", "letters"));
            assertTrue(text(m, 0).indexOf("Ada") < 0, text(m, 0));
            // the answerer cancels every confirmation: the letter must survive
            com.codename1.wordprocessing.Document before = m.getDocument();
            d.run("mailings.envelopes", null);
            d.run("mailings.labels", null);
            assertSame(before, m.getDocument());
        });
    }
}
