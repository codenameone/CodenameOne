/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.wordprocessing;

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Word fields ODF has no element for, and Word form fields, come back from an ODT save as
/// the same fields with their results; they used to come back as plain text or as two marks.
class OdtWholeFieldTest extends UITestBase {
    private static List<Field> fields(Document d) {
        List<Field> out = new ArrayList<Field>();
        for (Block b : d.blocks) {
            if (b instanceof Paragraph) {
                RichText t = ((Paragraph) b).text;
                for (int i = 0; i < t.runCount(); i++) {
                    if (t.runObject(i) instanceof Field) {
                        out.add((Field) t.runObject(i));
                    }
                }
            }
        }
        return out;
    }

    @Test
    void unmappedAndFormFieldsSurviveOdt() throws IOException {
        String[][] cases = {{"DOCPROPERTY Company", "Acme"}, {"IF 1 = 1 \"yes\" \"no\"", "yes"},
            {"SECTIONPAGES", "3"}, {"PRINTDATE", "1/2/2020"}, {"EQ \\f(1,2)", "1/2"},
            {"FORMTEXT", "typed"}};
        List<Block> blocks = new ArrayList<Block>();
        for (int i = 0; i < cases.length; i++) {
            RichText.Builder t = new RichText.Builder();
            t.append("x ", TextStyle.DEFAULT);
            t.append(new Field(cases[i][0], cases[i][1], false), TextStyle.DEFAULT);
            t.append(" y", TextStyle.DEFAULT);
            blocks.add(new Paragraph("p" + i, t.build()));
        }
        Document d = new Document(blocks, PageSpec.A4, "t", 100);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.ODT);
        Document back = Document.read(new ByteArrayInputStream(out.toByteArray()), Document.Format.ODT);
        List<Field> got = fields(back);
        assertEquals(cases.length, got.size());
        for (int i = 0; i < cases.length; i++) {
            assertEquals(cases[i][0], got.get(i).instruction);
            assertEquals(cases[i][1], got.get(i).result);
            assertTrue(((Paragraph) back.blocks.get(i)).text.toString().endsWith(" y"));
        }
    }
}
