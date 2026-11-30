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
package com.codename1.wordprocessing;

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Mail merge over CSV records, rules, envelopes and labels, and field updating, locking and
/// codes: the model, layout, PDF and the codecs.
class MailMergeTest extends UITestBase {
    private static final String CSV = "First Name,Last Name,City,Plan\n"
            + "Ada,Lovelace,London,gold\n"
            + "\"Grace\",\"Hopper, Rear Admiral\",Arlington,free\r\n"
            + "Alan,Turing,Wilmslow,gold\n\n";

    static Document template() {
        List<Block> b = new ArrayList<Block>();
        TextStyle st = TextStyle.DEFAULT;
        b.add(new Paragraph("p1", new RichText.Builder().append(MailMerge.greetingLine("Dear"), st).build()));
        b.add(new Paragraph("p2", new RichText.Builder().append("You live in ", st)
                .append(MailMerge.mergeField("City"), st).append(".", st)
                .append(MailMerge.skipIf("Plan", "free"), st).build()));
        return new Document(b, null, "Letter", 10);
    }

    @Test
    void csvParsesQuotesAndBlankLines() {
        List<String[]> rows = MailMerge.parseCsv(CSV);
        assertEquals(4, rows.size());
        assertEquals("Hopper, Rear Admiral", rows.get(2)[1]);
        MailMerge m = MailMerge.fromCsv(CSV);
        assertEquals(3, m.size());
        assertEquals("Arlington", m.value(1, "city"));
        assertEquals(2, m.find("wilm", -1));
        assertEquals(0, m.find("lovelace", 2));
    }

    @Test
    void previewMergesAndFinishes() throws Exception {
        MailMerge m = MailMerge.fromCsv(CSV);
        Document t = template();
        Document p = m.preview(t, 0);
        assertEquals("Dear Ada Lovelace,", ((Paragraph) p.blocks.get(0)).text.displayText());
        assertEquals("You live in London.", ((Paragraph) p.blocks.get(1)).text.displayText());
        Document back = m.preview(p, -1);
        assertTrue(((Paragraph) back.blocks.get(1)).text.displayText().indexOf("City") > 0);
        assertTrue(m.skipped(t, 1));
        List<Document> each = m.mergeEach(t);
        assertEquals(2, each.size());
        assertFalse(((Paragraph) each.get(1).blocks.get(1)).text.hasObjects());
        Document all = m.mergeCombined(t);
        assertEquals(4, all.blocks.size());
        assertTrue(((Paragraph) all.blocks.get(2)).pageBreak);
        assertEquals("You live in Wilmslow.", ((Paragraph) all.blocks.get(3)).text.displayText());
        assertTrue(m.missingFields(t).isEmpty());
        assertTrue(m.match("City", "Town"));
        assertEquals("[City]", m.missingFields(t).toString());
        assertTrue(m.set(0, "Town", "Paris"));
        assertEquals("Paris", m.value(0, "Town"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfExport.write(all, out);
        assertTrue(out.size() > 0);
    }

    @Test
    void mergeFieldsRoundTripEveryFormat() throws Exception {
        Document t = MailMerge.fromCsv(CSV).preview(template(), 2);
        Document.Format[] fs = {Document.Format.DOCX, Document.Format.ODT, Document.Format.NATIVE};
        for (int i = 0; i < fs.length; i++) {
            Document r = ReferencesTest.roundTrip(t, fs[i]);
            Inline o = ((Paragraph) r.blocks.get(1)).text.objectAt(12);
            assertTrue(o instanceof Field, fs[i] + " keeps the merge field");
            assertEquals("City", MailMerge.fieldName((Field) o), fs[i].toString());
            assertEquals("Wilmslow", ((Field) o).result, fs[i].toString());
        }
    }

    @Test
    void envelopesAndLabelsLayOut() throws Exception {
        Document env = MailMerge.envelope("Ada Lovelace\n12 St James's Square\nLondon", "Codename One");
        assertEquals(684f, env.page.width, 0.01f);
        assertTrue(new DocumentLayout(env, new PdfMeasurer(), env.page).getPageCount() == 1);
        Document labels = MailMerge.fromCsv(CSV).labels(2);
        assertTrue(labels.blocks.get(0) instanceof Table);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfExport.write(labels, out);
        assertTrue(out.size() > 0);
    }

    @Test
    void fieldsUpdateLockAndShowCodes() throws Exception {
        TextStyle st = TextStyle.DEFAULT;
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph("p1", new RichText.Builder().append(new Field("TITLE", "", false), st)
                .append(new Field("AUTHOR", "old", true), st)
                .append(new Field("FILENAME", "", false), st).append(new Field("DATE \\@ \"yyyy\"", "", false), st)
                .append(new Field("PAGE", "1", false, true), st).build()));
        Document d = MailMerge.updateFields(new Document(b, null, "Report", 5), "Ada", "r.docx", 0L);
        String text = ((Paragraph) d.blocks.get(0)).text.displayText();
        assertTrue(text.startsWith("Reportoldr.docx19"), text);
        assertTrue(text.endsWith("{ PAGE }"), text);
        Field f = new Field("PAGE", "1", false);
        assertTrue(f.withLocked(true).locked);
        assertEquals("NUMPAGES", f.withInstruction("NUMPAGES").type());
        DocumentLayout layout = new DocumentLayout(d, new PdfMeasurer(), PageSpec.LETTER);
        assertEquals(1, layout.getPageCount());
        Document r = ReferencesTest.roundTrip(d, Document.Format.DOCX);
        Inline locked = ((Paragraph) r.blocks.get(0)).text.objectAt(1);
        assertTrue(locked instanceof Field && ((Field) locked).locked);
    }
}
