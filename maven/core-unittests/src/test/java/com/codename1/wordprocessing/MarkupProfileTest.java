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

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// MarkupProfile per format and feature, the DocumentModel block filter, Block.withId and the
/// AsciiDoc constructs the model holds as structure.
class MarkupProfileTest extends UITestBase {
    private static final TextStyle S = TextStyle.DEFAULT;

    private static Paragraph styled(String id, TextStyle s) {
        RichText t = new RichText.Builder().append("plain ", S).append("marked", s)
                .append(" end", S).build();
        return new Paragraph(id, t);
    }

    private static Document doc(Block... blocks) {
        List<Block> l = new ArrayList<Block>();
        for (Block b : blocks) {
            l.add(b);
        }
        return new Document(l, null, null, 10);
    }

    private static boolean reports(List<MarkupIssue> issues, MarkupProfile.Feature f) {
        for (MarkupIssue i : issues) {
            if (i.getFeature() == f) {
                return true;
            }
        }
        return false;
    }

    private static void inlineFeature(Document.Format format, MarkupProfile.Feature f,
            TextStyle s) {
        MarkupProfile p = MarkupProfile.forFormat(format);
        // a block read from the format holds only what the format keeps
        Paragraph para = (Paragraph) p.conform(styled("p1", S));
        Paragraph marked = styled("p1", s);
        List<MarkupIssue> issues = p.check(doc(marked));
        if (p.allows(f)) {
            assertFalse(reports(issues, f), format + " " + f + " " + issues);
            assertSame(marked, p.conform(marked), format + " " + f + " " + issues);
        } else {
            assertTrue(reports(issues, f), format + " " + f + " " + issues);
            MarkupIssue i = issues.get(0);
            assertEquals("p1", i.getBlockId());
            assertEquals(6, i.getStart());
            assertEquals(12, i.getEnd());
            assertTrue(i.getMessage().endsWith("not supported in "
                    + (format == Document.Format.MARKDOWN ? "Markdown" : "AsciiDoc")), i.getMessage());
            Block c = p.conform(marked);
            assertTrue(p.check(c).isEmpty(), format + " " + f + " " + p.check(c));
            assertEquals(marked.text.displayText(), ((Paragraph) c).text.displayText());
        }
        assertNotNull(para);
    }

    private static void allInline(Document.Format format) {
        inlineFeature(format, MarkupProfile.Feature.BOLD, S.withBold(true));
        inlineFeature(format, MarkupProfile.Feature.ITALIC, S.withItalic(true));
        inlineFeature(format, MarkupProfile.Feature.UNDERLINE, S.withUnderline(true));
        inlineFeature(format, MarkupProfile.Feature.STRIKETHROUGH, S.withStrike(true));
        inlineFeature(format, MarkupProfile.Feature.CODE, S.withFont("Monospace"));
        inlineFeature(format, MarkupProfile.Feature.SUPERSCRIPT,
                S.withScript(TextStyle.SUPERSCRIPT));
        inlineFeature(format, MarkupProfile.Feature.SUBSCRIPT, S.withScript(TextStyle.SUBSCRIPT));
        inlineFeature(format, MarkupProfile.Feature.COLOR, S.withColor(0xff0000));
        inlineFeature(format, MarkupProfile.Feature.FONT_SIZE, S.withSize(30));
        inlineFeature(format, MarkupProfile.Feature.FONT_FAMILY, S.withFont("Sans"));
    }

    @Test
    void markdownInlineFeatures() {
        allInline(Document.Format.MARKDOWN);
    }

    @Test
    void asciiDocInlineFeatures() {
        allInline(Document.Format.ASCIIDOC);
    }

    private static void blockFeature(Document.Format format, MarkupProfile.Feature f, Block b) {
        MarkupProfile p = MarkupProfile.forFormat(format);
        List<MarkupIssue> issues = p.check(doc(b));
        if (p.allows(f)) {
            assertFalse(reports(issues, f), format + " " + f + " " + issues);
        } else {
            assertTrue(reports(issues, f), format + " " + f + " " + issues);
            assertFalse(reports(p.check(p.conform(b)), f), format + " " + f);
        }
    }

    private static void allBlocks(Document.Format format) {
        RichText t = RichText.of("Some words");
        blockFeature(format, MarkupProfile.Feature.HEADINGS, new Paragraph("h", t).withStyle("Heading2"));
        blockFeature(format, MarkupProfile.Feature.QUOTES, new Paragraph("q", t).withStyle("Quote"));
        blockFeature(format, MarkupProfile.Feature.ADMONITIONS, new Paragraph("n", t).withStyle("Note"));
        blockFeature(format, MarkupProfile.Feature.ALIGNMENT, new Paragraph("a", t).withAlign("center"));
        blockFeature(format, MarkupProfile.Feature.INDENT, new Paragraph("i", t).withIndents(40, 0, 0));
        blockFeature(format, MarkupProfile.Feature.LISTS, new Paragraph("l", t).withList("bullet", 0));
    }

    @Test
    void markdownBlockFeatures() {
        allBlocks(Document.Format.MARKDOWN);
    }

    @Test
    void asciiDocBlockFeatures() {
        allBlocks(Document.Format.ASCIIDOC);
    }

    @Test
    void profilesDifferWhereTheFormatsDo() {
        MarkupProfile md = MarkupProfile.forFormat(Document.Format.MARKDOWN);
        MarkupProfile ad = MarkupProfile.forFormat(Document.Format.ASCIIDOC);
        assertFalse(md.allows(MarkupProfile.Feature.UNDERLINE));
        assertTrue(ad.allows(MarkupProfile.Feature.UNDERLINE));
        assertFalse(md.allows(MarkupProfile.Feature.ADMONITIONS));
        assertTrue(ad.allows(MarkupProfile.Feature.ADMONITIONS));
        assertFalse(ad.allows(MarkupProfile.Feature.COLOR));
        assertThrows(IllegalArgumentException.class,
                () -> MarkupProfile.forFormat(Document.Format.DOCX));
        Paragraph u = styled("p1", S.withUnderline(true));
        assertEquals("Underline is not supported in Markdown", md.check(doc(u)).get(0).getMessage());
    }

    @Test
    void rawBlocksAreLeftAlone() throws Exception {
        Document d = Document.fromString("[sidebar]\n****\nAside\n****\n", Document.Format.ASCIIDOC);
        assertTrue(MarkupProfile.isRaw(d.blocks.get(0)), d.blocks.toString());
        assertTrue(MarkupProfile.forFormat(Document.Format.ASCIIDOC).check(d).isEmpty());
    }

    @Test
    void blockFilterConformsEdits() {
        Paragraph keep = styled("p1", S.withColor(0xff0000));
        DocumentModel m = new DocumentModel(doc(keep));
        m.setBlockFilter(MarkupProfile.forFormat(Document.Format.MARKDOWN));
        assertSame(keep, m.getDocument().blocks.get(0), "installing does not rewrite");
        Paragraph edited = styled("p2", S.withUnderline(true));
        m.setDocument(doc(keep, edited));
        assertSame(keep, m.getDocument().blocks.get(0), "an unchanged block is not filtered");
        Paragraph got = (Paragraph) m.getDocument().blocks.get(1);
        assertEquals("p2", got.id);
        assertFalse(got.text.styleAt(8).underline);
        m.setBlockFilter(new BlockFilter() {
            @Override
            public Block filter(Block b) {
                return "p3".equals(b.id()) ? null : b.withId("other");
            }
        });
        m.setDocument(doc(keep, edited.withText(RichText.of("x")), new Paragraph("p3", RichText.of("y"))));
        assertEquals(2, m.getDocument().blocks.size());
        assertEquals("p2", m.getDocument().blocks.get(1).id(), "the id is restored");
        m.undo();
        assertEquals(2, m.getDocument().blocks.size());
        assertSame(got, m.getDocument().blocks.get(1), "undo restores without filtering");
        m.setBlockFilter(null);
        assertEquals(null, m.getBlockFilter());
    }

    @Test
    void withIdCopiesEveryBlock() throws Exception {
        Document d = Document.fromString("Para\n\n|===\n|a |b\n|===\n\nimage::x.png[pic,10,20]\n",
                Document.Format.ASCIIDOC);
        List<Block> l = new ArrayList<Block>(d.blocks);
        l.add(new SectionBreak("s", null, true));
        for (Block b : l) {
            Block c = b.withId("new");
            assertEquals("new", c.id());
            assertEquals(b.getClass(), c.getClass());
            assertEquals(b.withId(b.id()), b, b.toString());
            assertEquals(MarkupSource.of(b, Document.Format.ASCIIDOC),
                    MarkupSource.of(c, Document.Format.ASCIIDOC));
        }
    }

    @Test
    void asciiDocStructure() throws Exception {
        String src = "= Title\n\n== Section\n\n[[anchor]]\n* one\n** two\n\n. first\n\n"
                + "[source,java]\n----\nint x = 1;\n  y();\n----\n\nNOTE: careful\n\n"
                + "See <<anchor,there>> and https://x.org[site].\n";
        Document d = Document.fromString(src, Document.Format.ASCIIDOC);
        StringBuilder styles = new StringBuilder();
        String code = null;
        for (Block b : d.blocks) {
            if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                styles.append(p.style).append(p.list.length() > 0 ? ":" + p.list + p.listLevel : "")
                        .append(' ');
                if ("Code".equals(p.style)) {
                    code = p.text.displayText();
                }
            }
        }
        String s = styles.toString();
        assertTrue(s.contains("Title") && s.contains("Heading1") && s.contains("Note"), s);
        assertEquals("int x = 1;\n  y();", code);
        assertEquals(src, d.toString(Document.Format.ASCIIDOC));
        // the canonical writer, which an edited block gets, keeps the same structure
        String canon = AsciiDocCorpusTest.nativeRoundTrip(d).toString(Document.Format.ASCIIDOC);
        assertTrue(canon.contains("[source,java]\n----\nint x = 1;\n  y();\n----"), canon);
        assertTrue(canon.contains("<<anchor,there>>") && canon.contains("NOTE: careful"), canon);
    }
}
