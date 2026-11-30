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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Equations: the linear format, the box layout and the formats that carry them.
class EquationTest extends UITestBase {
    private static final String[] SAMPLES = {
        "x^2", "a_i", "(a+b)/c", "sqrt(x)", "\\sum_(i=1)^n i^2", "\\alpha+\\beta", "x_1^2",
        "\\int_0^1 f(x) dx", "\\matrix(a&b@c&d)", "\\hat x", "\\frac{a}{b}+1", "\\sqrt[3]{y}",
        "\"if \" x>0", "[0,1)", "E=m c^2", "2x/(y+1)", "\\vec v_1"
    };

    @Test
    void parsesTheStructures() {
        assertEquals(MathNode.SUP, MathLinear.parse("x^2").kind);
        assertEquals(MathNode.SUB, MathLinear.parse("a_i").kind);
        MathNode f = MathLinear.parse("(a+b)/c");
        assertEquals(MathNode.FRAC, f.kind);
        assertEquals(MathNode.ROW, f.child(0).kind);
        assertEquals("c", f.child(1).text);
        assertEquals(MathNode.ROOT, MathLinear.parse("sqrt(x)").kind);
        MathNode s = MathLinear.parse("\\sum_(i=1)^n i");
        assertEquals(MathNode.NARY, s.kind);
        assertEquals(String.valueOf((char) 0x2211), s.text);
        assertEquals("n", s.child(1).text);
        assertEquals(String.valueOf((char) 0x3b1), MathLinear.parse("\\alpha").text);
        MathNode m = MathLinear.parse("\\matrix(a&b@c&d)");
        assertEquals(MathNode.MATRIX, m.kind);
        assertEquals(4, m.childCount());
        assertEquals("2", m.text);
        assertEquals(MathNode.ACCENT, MathLinear.parse("\\hat x").kind);
        assertEquals(MathNode.FRAC, MathLinear.parse("\\frac{a}{b}").kind);
        assertEquals(MathNode.TEXT, MathLinear.parse("\"if\"").kind);
        assertEquals(MathNode.DELIM, MathLinear.parse("[0,1)").kind);
        MathNode r = MathLinear.parse("\\sqrt[3]{y}");
        assertEquals("3", r.child(1).text);
    }

    @Test
    void linearTextRoundTrips() {
        for (String t : SAMPLES) {
            MathNode n = MathLinear.parse(t);
            String linear = MathLinear.format(n);
            assertEquals(n, MathLinear.parse(linear), t + " -> " + linear);
            assertEquals(linear, new Equation(linear, false, true).linear, t);
        }
        // hostile input never throws and still canonicalizes
        String[] junk = {"", ")", "x^", "(((", "\\", "\\nope", "/", "a/", "\\matrix(", "]&@"};
        for (String t : junk) {
            Equation e = new Equation(t, false, true);
            assertEquals(e.linear, new Equation(e.linear, false, true).linear, t);
        }
    }

    private static Document doc(Equation... eqs) {
        List<Block> blocks = new ArrayList<Block>();
        for (int i = 0; i < eqs.length; i++) {
            RichText t = new RichText.Builder().append("E ", TextStyle.DEFAULT)
                    .append(eqs[i], TextStyle.DEFAULT).append(" end", TextStyle.DEFAULT).build();
            blocks.add(new Paragraph("p" + i, "Normal", Paragraph.LEFT, Paragraph.NO_LIST, 0, 0, 0, 0, 0,
                    1, false, false, t));
        }
        return new Document(blocks, DocumentLayoutTest.SMALL, null, 1000);
    }

    private static List<Equation> equations(Document d) {
        List<Equation> out = new ArrayList<Equation>();
        for (Block b : d.blocks) {
            if (b instanceof Paragraph) {
                RichText t = ((Paragraph) b).text;
                for (int i = 0; i < t.runCount(); i++) {
                    if (t.runObject(i) instanceof Equation) {
                        out.add((Equation) t.runObject(i));
                    }
                }
            }
        }
        return out;
    }

    private static byte[] write(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, f);
        return out.toByteArray();
    }

    private static Equation[] all() {
        Equation[] out = new Equation[SAMPLES.length];
        for (int i = 0; i < SAMPLES.length; i++) {
            out[i] = new Equation(SAMPLES[i], i % 3 == 0, true);
        }
        return out;
    }

    @Test
    void roundTripsThroughDocxOdtAndNative() throws IOException {
        Equation[] eqs = all();
        Document d = doc(eqs);
        Document.Format[] formats = {Document.Format.DOCX, Document.Format.ODT, Document.Format.NATIVE};
        for (Document.Format f : formats) {
            Document back = Document.read(new ByteArrayInputStream(write(d, f)), f);
            List<Equation> got = equations(back);
            assertEquals(eqs.length, got.size(), f.toString());
            for (int i = 0; i < eqs.length; i++) {
                assertEquals(eqs[i].linear, got.get(i).linear, f + " " + SAMPLES[i]);
                assertEquals(eqs[i].display, got.get(i).display, f + " display " + SAMPLES[i]);
            }
        }
    }

    @Test
    void writesOmmlStructures() throws IOException {
        StringBuilder b = new StringBuilder();
        for (Equation e : all()) {
            MathXml.omml(b, e);
        }
        String x = b.toString();
        String[] tags = {"<m:oMathPara>", "<m:f>", "<m:rad>", "<m:sSup>", "<m:sSub>", "<m:sSubSup>",
            "<m:nary>", "<m:d>", "<m:m>", "<m:acc>", "<m:r>", "<m:nor/>"};
        for (String t : tags) {
            assertTrue(x.contains(t), t);
        }
    }

    @Test
    void readsWordOmmlDefaults() throws IOException {
        String xml = "<m:oMath xmlns:m=\"" + MathXml.OMML_NS + "\"><m:nary><m:sub><m:r><m:t>0</m:t></m:r></m:sub>"
                + "<m:sup><m:r><m:t>1</m:t></m:r></m:sup><m:e><m:r><m:t>x</m:t></m:r></m:e></m:nary>"
                + "<m:d><m:e><m:r><m:t>a</m:t></m:r></m:e></m:d></m:oMath>";
        com.codename1.impl.xml.XmlScanner x = new com.codename1.impl.xml.XmlScanner(
                new ByteArrayInputStream(xml.getBytes("UTF-8")));
        while (x.next() != com.codename1.impl.xml.XmlScanner.START) {
            // advance to the root
        }
        MathNode n = MathXml.readOmml(x);
        assertEquals(MathNode.ROW, n.kind);
        assertEquals(MathNode.NARY, n.child(0).kind);
        assertEquals(String.valueOf((char) 0x222b), n.child(0).text);
        assertEquals("()", n.child(1).text);
    }

    @Test
    void laysOutBuiltUpWithScriptsAndBars() {
        Equation e = new Equation("(a+b)/c + x^2", false, true);
        DocumentLayout l = new DocumentLayout(doc(e), DocumentLayoutTest.FIXED);
        LayoutPage p = l.getPage(0);
        float aBase = Float.NaN;
        float cBase = Float.NaN;
        float xSize = 0;
        float twoSize = 0;
        boolean bar = false;
        for (LayoutItem it : p.getItems()) {
            if (it.kind == LayoutItem.LINE) {
                bar = true;
            } else if (it.kind == LayoutItem.TEXT && it.paragraphId == null) {
                if ("a".equals(it.text)) {
                    aBase = it.baseline;
                } else if ("c".equals(it.text)) {
                    cBase = it.baseline;
                } else if ("x".equals(it.text)) {
                    xSize = it.style.size;
                } else if ("2".equals(it.text)) {
                    twoSize = it.style.size;
                }
            }
        }
        assertTrue(bar, "a fraction bar");
        assertTrue(aBase < cBase, "numerator above denominator");
        assertTrue(twoSize > 0 && twoSize < xSize, "the script is smaller");
        Equation linear = e.withProfessional(false);
        DocumentLayout l2 = new DocumentLayout(doc(linear), DocumentLayoutTest.FIXED);
        boolean found = false;
        for (LayoutItem it : l2.getPage(0).getItems()) {
            if (it.kind == LayoutItem.TEXT && it.text.indexOf('/') >= 0) {
                found = true;
            }
        }
        assertTrue(found, "linear form shows its text");
        assertFalse(e.withDisplay(true).equals(e));
    }

    @Test
    void exportsToPdf() throws IOException {
        byte[] pdf = write(doc(all()), Document.Format.PDF);
        assertNotNull(pdf);
        assertTrue(pdf.length > 100);
    }
}
