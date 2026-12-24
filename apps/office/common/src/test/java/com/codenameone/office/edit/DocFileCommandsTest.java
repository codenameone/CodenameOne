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
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.PageSpec;
import java.io.ByteArrayOutputStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Properties, marking final, page setup, vertical alignment and page images run from their
/// commands.
@CodenameOneTest
public class DocFileCommandsTest {
    @Test
    public void fileAndPageCommands() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            DocumentModel m = d.view.getModel();
            assertNull(d.set.run("file.properties", "Quarterly report"));
            assertEquals("Quarterly report", m.getDocument().title);

            assertNull(d.set.run("file.protect", "final"));
            assertEquals(Document.READ_ONLY, m.getDocument().protection);
            assertNull(d.set.run("file.protect", "editable"));
            assertEquals(Document.NO_PROTECTION, m.getDocument().protection);
            assertNotNull(d.set.run("file.protect", "maybe"));

            assertNull(d.set.run("layout.verticalAlign", "center"));
            assertEquals(PageSpec.VALIGN_CENTER, m.getDocument().page.verticalAlign);
            assertNull(d.set.run("layout.pageSetup", "612 792 36"));
            PageSpec p = m.getDocument().page;
            assertEquals(612f, p.width, 0.01f);
            assertEquals(36f, p.left, 0.01f);
            assertEquals(PageSpec.VALIGN_CENTER, p.verticalAlign, "page setup keeps the alignment");
            assertNotNull(d.set.run("layout.pageSetup", "10 10 2"));
            assertNotNull(d.set.run("layout.verticalAlign", "sideways"));

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Imports.pageImages(m.getDocument(), out);
            byte[] zip = out.toByteArray();
            assertTrue(zip.length > 100 && zip[0] == 'P' && zip[1] == 'K', "a zip of page images");
        });
    }
}
