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

import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.PageSpec;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.SectionBreak;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/// Odd and even headers, linking a section to the previous one and the watermark run from
/// their commands.
public class DocSectionsTest {
    @Test
    public void oddEvenLinkAndWatermark() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            DocumentModel m = d.view.getModel();
            List<Block> blocks = new ArrayList<Block>();
            blocks.add(new SectionBreak("s1", PageSpec.A4, true));
            blocks.add(new Paragraph("p1", RichText.of("Body")));
            List<Block> head = new ArrayList<Block>();
            head.add(new Paragraph("h1", RichText.of("Head")));
            m.setDocument(new Document(blocks, PageSpec.A4, null, 10).withHeaders(head, null, null, null));

            assertNull(d.set.run("layout.differentOddEven", null));
            assertNotNull(m.getDocument().evenHeader);
            assertNull(d.set.run("layout.differentOddEven", null));
            assertNull(m.getDocument().evenHeader);

            assertNull(d.set.run("layout.linkToPrevious", null));
            SectionBreak br = (SectionBreak) m.getDocument().blocks.get(0);
            assertNotNull(br.headers, "unlinked: the section has its own copy");
            assertEquals(1, br.headers.header.size());
            assertNull(d.set.run("layout.linkToPrevious", null));
            assertNull(((SectionBreak) m.getDocument().blocks.get(0)).headers);

            assertNull(d.set.run("design.watermark", "DRAFT"));
            assertEquals("DRAFT", m.getDocument().watermark);
            assertNull(d.set.run("design.watermark", "none"));
            assertEquals("", m.getDocument().watermark);
        });
    }
}
