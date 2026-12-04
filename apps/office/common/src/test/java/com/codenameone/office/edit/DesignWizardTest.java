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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Image;
import com.codename1.wordprocessing.DesignSystem;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/// The Design wizard's previews: the person's own document under each design, never the open one.
@CodenameOneTest
public class DesignWizardTest {
    @Test
    public void previewsAreDistinctAndLeaveTheDocumentAlone() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            Document doc = d.view.getModel().getDocument();
            doc = doc.withBlocks(java.util.Arrays.asList(
                    (com.codename1.wordprocessing.Block) new Paragraph("a", RichText.of("Quarterly Results")),
                    new Paragraph("b", RichText.of("Revenue grew this quarter across every region we serve, led "
                            + "by new accounts and a strong renewal season in the north."))));
            d.view.getModel().setDocument(doc);
            Document before = d.view.getModel().getDocument();
            Set<String> seen = new HashSet<String>();
            for (DesignSystem s : DesignSystem.builtIn()) {
                Image img = DesignWizard.preview(before, s, 120);
                assertEquals(120, img.getWidth());
                assertTrue(img.getHeight() > 120, "a portrait page");
                int[] rgb = img.getRGB();
                long sum = 0;
                for (int i = 0; i < rgb.length; i++) {
                    sum = sum * 31 + rgb[i];
                }
                assertTrue(seen.add(String.valueOf(sum)), "preview of " + s.name + " repeats another");
            }
            assertSame(before, d.view.getModel().getDocument());
            assertEquals(null, d.run("design.wizard", DesignSystem.builtIn()[1].name));
            assertEquals(DesignSystem.builtIn()[1].name, d.view.getModel().getDocument().theme.name);
            assertTrue(d.view.getModel().undo());
            assertEquals(before.theme == null ? null : before.theme.name,
                    d.view.getModel().getDocument().theme == null ? null : d.view.getModel().getDocument().theme.name);
        });
    }
}
