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

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;

import java.util.ArrayList;
import java.util.List;

import static com.codename1.wordprocessing.DocumentLayoutTest.FIXED;
import static com.codename1.wordprocessing.DocumentLayoutTest.SMALL;
import static com.codename1.wordprocessing.DocumentLayoutTest.list;
import static com.codename1.wordprocessing.DocumentLayoutTest.para;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A long document keeps the items of only a few pages, and the pages it makes again are the
/// pages it made the first time.
class LazyPagesTest extends UITestBase {

    private static final String WORDS = "alpha beta gamma delta epsilon zeta eta theta iota kappa "
            + "lambda mu nu xi omicron pi rho sigma tau upsilon phi chi psi omega";

    private static Document mixed() {
        List<Block> blocks = new ArrayList<Block>();
        for (int i = 0; i < 60; i++) {
            if (i == 2) {
                blocks.add(new Picture("fl", DocumentInlineTest.PNG, "image/png", 30, 20, "")
                        .withWrap(Picture.SQUARE, Picture.LEFT, 0, 2));
            }
            if (i % 9 == 0) {
                blocks.add(para("h" + i, "Heading " + i).withKeepNext(true));
            }
            Paragraph p = para("p" + i, i + " " + WORDS + " " + WORDS);
            if (i % 5 == 1) {
                p = p.withList(Paragraph.NUMBERED, i % 2);
            } else if (i % 7 == 2) {
                p = p.withList(Paragraph.BULLET, 0);
            }
            if (i == 20) {
                p = p.withPageBreak(true);
            }
            blocks.add(p);
            if (i == 12) {
                RichText t = new RichText.Builder().append("page ", TextStyle.DEFAULT)
                        .append(new Field("PAGE", "1", false), TextStyle.DEFAULT)
                        .append(" of ", TextStyle.DEFAULT)
                        .append(new Field("NUMPAGES", "1", false), TextStyle.DEFAULT).build();
                blocks.add(new Paragraph("f", t));
            }
            if (i == 30) {
                // a row taller than a page: split across pages
                List<Block> tall = new ArrayList<Block>();
                for (int k = 0; k < 25; k++) {
                    tall.add(para("c" + k, "cell " + k));
                }
                List<List<List<Block>>> cells = new ArrayList<List<List<Block>>>();
                List<List<Block>> row = new ArrayList<List<Block>>();
                row.add(tall);
                row.add(list(para("d", "side")));
                cells.add(row);
                blocks.add(new Table("t", cells, new ArrayList<Table.Merge>(), 0));
            }
            if (i == 40) {
                blocks.add(new SectionBreak("s", new PageSpec(160, 120, 10, 10, 10, 10), true));
            }
            if (i == 45) {
                Note n = new Note("n1", Note.FOOTNOTE, null, list(para("q", "note")));
                blocks.add(new Paragraph("fn", new RichText.Builder().append("noted", TextStyle.DEFAULT)
                        .append(n, TextStyle.DEFAULT).build()));
                Note e = new Note("n2", Note.ENDNOTE, "*", list(para("e", "end note")));
                blocks.add(new Paragraph("en", new RichText.Builder().append("ended", TextStyle.DEFAULT)
                        .append(e, TextStyle.DEFAULT).build()));
            }
        }
        return new Document(blocks, SMALL, null, 1000);
    }

    private static DocumentLayout eager(Document d) {
        int was = DocumentLayout.defaultCacheSize;
        DocumentLayout.defaultCacheSize = Integer.MAX_VALUE;
        try {
            return new DocumentLayout(d, FIXED);
        } finally {
            DocumentLayout.defaultCacheSize = was;
        }
    }

    private static DocumentLayout lazy(Document d, int cache) {
        int was = DocumentLayout.defaultCacheSize;
        DocumentLayout.defaultCacheSize = cache;
        try {
            return new DocumentLayout(d, FIXED);
        } finally {
            DocumentLayout.defaultCacheSize = was;
        }
    }

    private static String sig(LayoutItem it) {
        return it.kind + "|" + it.x + "|" + it.y + "|" + it.width + "|" + it.height + "|"
                + it.baseline + "|" + it.text + "|" + it.paragraphId + "|" + it.start + "|"
                + it.field + "|" + it.color + "|" + it.turn + "|"
                + (it.style == null ? "" : it.style.size + "/" + it.style.bold);
    }

    private static String page(LayoutPage p) {
        StringBuilder sb = new StringBuilder();
        sb.append(p.getWidth()).append('x').append(p.getHeight()).append('\n');
        for (LayoutItem it : p.getItems()) {
            sb.append(sig(it)).append('\n');
        }
        return sb.toString();
    }

    @FormTest
    void farPagesDropTheirItems() {
        Document d = mixed();
        DocumentLayout l = lazy(d, 3);
        int n = l.getPageCount();
        assertTrue(n > 30, "pages: " + n);
        int pinned = 0;
        for (int p = 0; p < n; p++) {
            if (l.getPage(p).restart() == null) {
                pinned++;
            }
        }
        assertTrue(pinned < n / 3, "pinned " + pinned + " of " + n);
        boolean split = false;
        boolean after = false;
        for (int p = 0; p < n; p++) {
            DocumentLayout.Restart r = l.getPage(p).restart();
            if (r != null && r.mode == DocumentLayout.Restart.PLACE && r.splitMax != null) {
                split = true;
            }
            if (r != null && r.mode == DocumentLayout.Restart.AFTER) {
                after = true;
            }
        }
        assertTrue(split && after, "split " + split + " after " + after);
        for (int p = 0; p < n; p++) {
            assertTrue(!l.getPage(p).getItems().isEmpty());
            assertTrue(l.residentPages() <= pinned + 3, "resident " + l.residentPages());
        }
        for (int p = n - 1; p >= 0; p -= 3) {
            l.getPage(p).getItems();
            assertTrue(l.residentPages() <= pinned + 3, "resident " + l.residentPages());
        }
    }

    @FormTest
    void remadePagesMatchTheEagerLayout() {
        Document d = mixed();
        DocumentLayout e = eager(d);
        DocumentLayout l = lazy(d, 2);
        int n = e.getPageCount();
        assertEquals(n, l.getPageCount());
        assertEquals(n, e.residentPages());
        // in order (the continuing run), then scattered (every restart point on its own)
        for (int p = 0; p < n; p++) {
            assertEquals(page(e.getPage(p)), page(l.getPage(p)), "page " + p);
        }
        for (int k = 0; k < n; k++) {
            int p = (k * 7 + 3) % n;
            assertEquals(page(e.getPage(p)), page(l.getPage(p)), "page " + p);
        }
        String[] ids = {"p0", "h9", "p13", "f", "p21", "c3", "c20", "d", "p41", "fn", "p59", "q", "e"};
        for (String id : ids) {
            for (int off = 0; off < 12; off += 3) {
                TextPosition pos = new TextPosition(id, off);
                float[] a = e.caretRect(pos);
                float[] b = l.caretRect(pos);
                assertEquals(java.util.Arrays.toString(a), java.util.Arrays.toString(b), id + "@" + off);
            }
        }
        for (int k = 0; k < n; k++) {
            int p = (k * 11) % n;
            for (float y = 5; y < 120; y += 17) {
                for (float x = 3; x < 160; x += 29) {
                    assertEquals(String.valueOf(e.positionAt(p, x, y)),
                            String.valueOf(l.positionAt(p, x, y)), "hit " + p + " " + x + "," + y);
                }
            }
        }
    }
}
