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

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TypesettingTest extends UITestBase {

    @Test
    void liangPatternsHyphenateEnglish() {
        assertArrayEquals(new int[] {3}, LineBreaking.hyphenPoints("computer", true),
                "com-puter: put-er would leave two letters");
        assertArrayEquals(new int[] {2, 6}, LineBreaking.hyphenPoints("hyphenation", true),
                "hy-phen-ation");
        assertArrayEquals(new int[] {5}, LineBreaking.hyphenPoints("Teaching", true),
                "teach-ing, case folded");
        assertArrayEquals(new int[] {2, 4}, LineBreaking.hyphenPoints("associate", true),
                "Knuth's exception list");
        assertEquals(0, LineBreaking.hyphenPoints("computer", false).length);
    }

    @Test
    void liangPatternsHyphenateGerman() {
        assertArrayEquals(new int[] {3, 6, 10}, LineBreaking.hyphenPoints("Silbentrennung", true, "de-DE"),
                "Sil-ben-tren-nung");
        assertArrayEquals(new int[] {2, 5, 10, 16},
                LineBreaking.hyphenPoints("Donaudampfschifffahrt", true, "de"), "Do-nau-dampf-schiff-fahrt");
        assertArrayEquals(new int[] {3, 7, 11},
                LineBreaking.hyphenPoints("Fu\u00dfballmannschaft", true, "de-AT"), "Fuss-ball-mann-schaft, sharp s");
        assertArrayEquals(new int[] {2, 5}, LineBreaking.hyphenPoints("K\u00d6nigreich", true, "de"),
                "Koe-nig-reich, a Latin-1 capital folded");
    }

    @Test
    void liangPatternsHyphenateFrench() {
        assertArrayEquals(new int[] {2, 5, 7}, LineBreaking.hyphenPoints("hyph\u00e9nation", true, "fr-FR"),
                "hy-phe-na-tion");
        assertArrayEquals(new int[] {2, 5, 7}, LineBreaking.hyphenPoints("informatique", true, "fr"),
                "in-for-ma-tique");
    }

    @Test
    void liangPatternsHyphenateSpanish() {
        assertArrayEquals(new int[] {2, 4, 6}, LineBreaking.hyphenPoints("espa\u00f1ola", true, "es-ES"),
                "es-pa-nio-la");
        assertArrayEquals(new int[] {3, 6, 8}, LineBreaking.hyphenPoints("murci\u00e9lago", true, "es"),
                "mur-cie-la-go");
    }

    @Test
    void languagesWithoutPatternsDoNotHyphenate() {
        assertEquals(0, LineBreaking.hyphenPoints("hyphenation", true, "it").length);
        assertEquals(0, LineBreaking.hyphenPoints("Silbentrennung", true, "deu").length);
        assertArrayEquals(new int[] {2, 6}, LineBreaking.hyphenPoints("hyphenation", true, ""),
                "no stated language reads as English");
        assertArrayEquals(new int[] {2, 6}, LineBreaking.hyphenPoints("hyphenation", true, "en-GB"));
        assertArrayEquals(new int[] {4}, LineBreaking.hyphenPoints("abc\u00addefgh", true, "it"),
                "a soft hyphen still breaks");
    }

    @Test
    void layoutHyphenatesInTheTextsLanguage() {
        assertEquals("abcdefg silben-", languageLine("de-DE", 0));
        assertEquals("abcdefg", languageLine("it", 0));
    }

    private static String languageLine(String language, int index) {
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", "Normal", Paragraph.JUSTIFY, Paragraph.NO_LIST, 0, 0, 0, 0, 0, 1,
                false, false, RichText.of("abcdefg silbentrennung abc",
                TextStyle.DEFAULT.withLanguage(language))));
        DocumentLayout l = new DocumentLayout(new Document(blocks,
                DocumentLayoutTest.SMALL.withTextFlags(PageSpec.HYPHENATE), null, 1000), DocumentLayoutTest.FIXED);
        List<Float> ys = new ArrayList<Float>();
        for (LayoutItem it : l.getPage(0).getItems()) {
            if (it.kind == LayoutItem.TEXT && it.text.trim().length() > 0
                    && !ys.contains(Float.valueOf(it.y))) {
                ys.add(Float.valueOf(it.y));
            }
        }
        java.util.Collections.sort(ys);
        float y = ys.get(index).floatValue();
        StringBuilder out = new StringBuilder();
        for (LayoutItem it : l.getPage(0).getItems()) {
            if (it.kind == LayoutItem.TEXT && it.y == y && it.text.trim().length() > 0) {
                String t = it.text.trim();
                if ("-".equals(t) || out.length() == 0) {
                    out.append(t);
                } else {
                    out.append(' ').append(t);
                }
            }
        }
        return out.toString();
    }

    @Test
    void justifiedParagraphBreaksForTotalFit() {
        String text = "aaaaaa bb ccccccc ddddd eeee ffffff";
        // greedy fills the first line with "aaaaaa bb" and leaves "ccccccc ddddd" loose;
        // total fit, which may shrink spaces by a third, sets "aaaaaa bb ccccccc" 2pt
        // tight (ratio -0.5) rather than any loose first line
        assertEquals("aaaaaa bb", firstLine(Paragraph.LEFT, text));
        assertEquals("aaaaaa bb ccccccc", firstLine(Paragraph.JUSTIFY, text));
    }

    @Test
    void totalFitHyphenatesOnlyWhenTheDocumentAllows() {
        // the body is 100pt, 16 characters and a bit: "abcdefghi paper-" fills it, while
        // "abcdefghi" alone would leave a line with no space to stretch
        String text = "abcdefghi paperwork";
        assertEquals("abcdefghi paper-", line(Paragraph.JUSTIFY, text, 0, PageSpec.HYPHENATE));
        assertEquals("work", line(Paragraph.JUSTIFY, text, 1, PageSpec.HYPHENATE));
        assertEquals("abcdefghi", line(Paragraph.JUSTIFY, text, 0, 0));
    }

    @Test
    void justifiedLineShrinksItsSpacesRatherThanSetLoose() {
        // "aaaa bbbb cccc dd" is 17 characters, 2pt over the 100pt measure, but its three
        // spaces give 6pt of shrink: total fit sets it tight instead of leaving
        // "aaaa bbbb cccc" with 16pt to spread over two spaces
        String text = "aaaa bbbb cccc dd eeee";
        assertEquals("aaaa bbbb cccc", firstLine(Paragraph.LEFT, text));
        assertEquals("aaaa bbbb cccc dd", firstLine(Paragraph.JUSTIFY, text));
        assertEquals("eeee", line(Paragraph.JUSTIFY, text, 1));
    }

    @Test
    void longJustifiedParagraphStillLaysOut() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < DocumentLayout.TOTAL_FIT_LIMIT + 20; i++) {
            b.append("word ");
        }
        assertEquals("word word word", firstLine(Paragraph.JUSTIFY, b.toString().trim()));
    }

    private static String firstLine(String align, String text) {
        return line(align, text, 0, 0);
    }

    private static String line(String align, String text, int index) {
        return line(align, text, index, 0);
    }

    /// The text of one line of the first page, pieces joined by single spaces.
    private static String line(String align, String text, int index, int flags) {
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(DocumentLayoutTest.para("p1", text).withAlign(align));
        DocumentLayout l = new DocumentLayout(new Document(blocks,
                DocumentLayoutTest.SMALL.withTextFlags(flags), null, 1000), DocumentLayoutTest.FIXED);
        List<Float> ys = new ArrayList<Float>();
        for (LayoutItem it : l.getPage(0).getItems()) {
            if (it.kind == LayoutItem.TEXT && it.text.trim().length() > 0
                    && !ys.contains(Float.valueOf(it.y))) {
                ys.add(Float.valueOf(it.y));
            }
        }
        java.util.Collections.sort(ys);
        assertTrue(index < ys.size(), "line " + index + " exists");
        float y = ys.get(index).floatValue();
        StringBuilder out = new StringBuilder();
        for (LayoutItem it : l.getPage(0).getItems()) {
            if (it.kind == LayoutItem.TEXT && it.y == y && it.text.trim().length() > 0) {
                String t = it.text.trim();
                if ("-".equals(t) || out.length() == 0) {
                    out.append(t);
                } else {
                    out.append(' ').append(t);
                }
            }
        }
        return out.toString();
    }
}
