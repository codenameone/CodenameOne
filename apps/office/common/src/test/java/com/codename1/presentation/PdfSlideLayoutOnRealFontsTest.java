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
package com.codename1.presentation;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.LayoutItem;
import com.codename1.wordprocessing.PdfMeasurer;
import com.codename1.wordprocessing.ScreenMeasurer;
import com.codename1.wordprocessing.TextStyle;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// On the JavaSE port's real fonts, a code listing's lines sit in the slide PDF where the
/// screen puts them. The standard PDF fonts' own metrics set Menlo a little looser than the
/// screen does, which put a box drawn round one line about 10 pixels off by the end.
@CodenameOneTest
public class PdfSlideLayoutOnRealFontsTest {

    private static List<float[]> lines(TextBoxLayout l) {
        List<float[]> out = new ArrayList<float[]>();
        for (LayoutItem i : l.layout.getPage(0).getItems()) {
            if (i.kind == LayoutItem.TEXT) {
                out.add(new float[] {l.offsetX + i.x * l.shrink, l.offsetY + i.baseline * l.shrink});
            }
        }
        return out;
    }

    @Test
    public void codeListingLinesMatchTheScreen() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            code.append(i == 0 ? "" : "\n").append("    int value").append(i).append(" = compute(")
                    .append(i).append(");");
        }
        for (String font : new String[] {"Menlo", "Courier New", "Helvetica", "Times New Roman"}) {
            TextStyle st = TextStyle.DEFAULT.withFont(font).withSize(22);
            TextFrame f = TextFrame.of("c", code.toString(), st, null).withAnchor(TextFrame.MIDDLE);
            List<float[]> screen = lines(TextBoxLayout.of(f, 800, 500, new ScreenMeasurer()));
            List<float[]> pdf = lines(TextBoxLayout.of(f, 800, 500, SlidePdfExport.layoutMeasurer()));
            List<float[]> own = lines(TextBoxLayout.of(f, 800, 500, new PdfMeasurer()));
            float[] last = screen.get(screen.size() - 1);
            float[] ownLast = own.get(own.size() - 1);
            System.out.println("PDF-LAYOUT " + font + " last baseline screen " + last[1]
                    + " pdf-font metrics " + ownLast[1]);
            assertEquals(screen.size(), pdf.size(), font + ": the same runs");
            for (int i = 0; i < screen.size(); i++) {
                assertEquals(screen.get(i)[0], pdf.get(i)[0], 0.01f, font + " run " + i + " x");
                assertEquals(screen.get(i)[1], pdf.get(i)[1], 0.01f, font + " run " + i + " baseline");
            }
        }
    }

    // the words pdftotext finds on page 1: xMin, yMin, xMax, yMax, text
    private static List<String[]> words(File pdf) throws Exception {
        Process pr = new ProcessBuilder("pdftotext", "-bbox", "-f", "1", "-l", "1", pdf.getPath(), "-")
                .redirectErrorStream(true).start();
        String html = new String(pr.getInputStream().readAllBytes(), "UTF-8");
        pr.waitFor();
        List<String[]> out = new ArrayList<String[]>();
        int at = 0;
        while ((at = html.indexOf("<word ", at)) >= 0) {
            int end = html.indexOf("</word>", at);
            String tag = html.substring(at, html.indexOf('>', at));
            String text = html.substring(html.indexOf('>', at) + 1, end);
            out.add(new String[] {attr(tag, "xMin"), attr(tag, "yMin"), attr(tag, "xMax"),
                attr(tag, "yMax"), text});
            at = end;
        }
        return out;
    }

    private static String attr(String tag, String name) {
        int a = tag.indexOf(name + "=\"") + name.length() + 2;
        return tag.substring(a, tag.indexOf('"', a));
    }

    // The exported file itself: every word pdftotext finds sits where the screen laid it out.
    @Test
    public void exportedPdfPutsEveryWordWhereTheScreenDoes() throws Exception {
        boolean poppler;
        try {
            poppler = new ProcessBuilder("pdftotext", "-v").redirectErrorStream(true).start().waitFor() == 0;
        } catch (java.io.IOException e) {
            poppler = false;
        }
        Assumptions.assumeTrue(poppler, "pdftotext (poppler-utils) is not installed");
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            code.append(i == 0 ? "" : "\n").append("int value").append(i).append(" = compute(")
                    .append(i).append(");");
        }
        TextFrame listing = TextFrame.of("c", code.toString(),
                TextStyle.DEFAULT.withFont("Menlo").withSize(22), null).withAnchor(TextFrame.MIDDLE);
        TextFrame title = TextFrame.of("t", "Centred title over the listing", TextStyle.DEFAULT
                .withFont("Helvetica").withSize(30), com.codename1.wordprocessing.Paragraph.CENTER);
        List<SlideElement> els = new ArrayList<SlideElement>();
        ShapeElement code1 = ShapeElement.textBox("code", 60, 70, 840, 450, listing);
        ShapeElement head = ShapeElement.textBox("head", 60, 10, 840, 56, title);
        els.add(head);
        els.add(code1);
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s", null, null, els, null, Transition.DEFAULT, null, false));
        Presentation p = new Presentation(960, 540, slides, Theme.DEFAULT, "Code", 1, null);
        File pdf = Files.createTempFile("code-slide", ".pdf").toFile();
        try (FileOutputStream o = new FileOutputStream(pdf)) {
            SlidePdfExport.toPdf(p, new SlidePdfExport.Options()).save(o);
        }
        List<String[]> words = words(pdf);
        float worst = 0;
        ScreenMeasurer m = new ScreenMeasurer();
        for (ShapeElement e : new ShapeElement[] {head, code1}) {
            TextBoxLayout l = TextBoxLayout.of(e.text, e.width, e.height, m);
            for (LayoutItem i : l.layout.getPage(0).getItems()) {
                if (i.kind != LayoutItem.TEXT || i.text.trim().length() == 0) {
                    continue;
                }
                String first = i.text.trim();
                int sp = first.indexOf(' ');
                if (sp > 0) {
                    first = first.substring(0, sp);
                }
                float lead = m.width(i.text.substring(0, i.text.indexOf(first)), i.style);
                float x = e.x + l.offsetX + (i.x + lead) * l.shrink;
                float base = e.y + l.offsetY + i.baseline * l.shrink;
                String[] best = null;
                for (String[] w : words) {
                    if (w[4].equals(first) && (best == null || Math.abs(Float.parseFloat(w[3]) - base)
                            < Math.abs(Float.parseFloat(best[3]) - base))) {
                        best = w;
                    }
                }
                assertTrue(best != null, "pdftotext finds " + first);
                float dx = Math.abs(Float.parseFloat(best[0]) - x);
                // pdftotext's box ends at the font's descent below the baseline
                float yMax = Float.parseFloat(best[3]);
                float below = yMax - base;
                worst = Math.max(worst, dx);
                System.out.println("PDF-WORD " + first + " x " + x + "/" + best[0] + " base " + base
                        + " yMax " + yMax + " below " + below);
                assertTrue(dx < 1, first + ": x " + best[0] + " where the screen has " + x);
                // drawn at its laid out width: the word ends where the screen's does
                float right = x + m.width(first, i.style) * l.shrink;
                assertTrue(Math.abs(Float.parseFloat(best[2]) - right) < 1.5f, first + ": ends at "
                        + best[2] + " where the screen's ends at " + right);
                assertTrue(below > -0.5f && below < i.style.size * 0.35f, first + ": baseline "
                        + base + " but the word's box ends at " + yMax);
            }
        }
        System.out.println("PDF-WORST x " + worst);
        String out = System.getProperty("journey.out");
        if (out != null) {
            Files.copy(pdf.toPath(), new File(out, "code-slide.pdf").toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
