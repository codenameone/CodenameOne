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
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Source markup the model does not hold that a save repeats with its real values: the
/// document defaults, unedited built-in styles, row properties and comment paragraphs.
class DocxSourceMarkupTest extends UITestBase {
    private static final String RELS = "<Relationships xmlns=\"r\"><Relationship Id=\"rId1\" "
            + "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" "
            + "Target=\"styles.xml\"/><Relationship Id=\"rId2\" "
            + "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/comments\" "
            + "Target=\"comments.xml\"/></Relationships>";
    private static final String DEFAULTS = "<w:docDefaults><w:rPrDefault><w:rPr><w:color w:val=\"FF00FF\"/>"
            + "<w:sz w:val=\"64\"/><w:lang w:val=\"en-GB\" w:bidi=\"he-IL\"/></w:rPr></w:rPrDefault>"
            + "</w:docDefaults>";
    private static final String NORMAL = "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\">"
            + "<w:name w:val=\"Normal\"/><w:qFormat/><w:rPr><w:color w:val=\"auto\"/>"
            + "<w:lang w:val=\"de-DE\"/></w:rPr></w:style>";
    private static final String COMMENT_BODY = "<w:p><w:pPr><w:pStyle w:val=\"CommentText\"/></w:pPr>"
            + "<w:r><w:rPr><w:rStyle w:val=\"CommentReference\"/></w:rPr><w:annotationRef/></w:r>"
            + "<w:r><w:t>Note</w:t></w:r></w:p>";

    private static Document source() throws IOException {
        String body = "<w:document xmlns:w=\"w\"><w:body><w:p><w:commentRangeStart w:id=\"0\"/><w:r>"
                + "<w:t>Hi</w:t></w:r><w:commentRangeEnd w:id=\"0\"/></w:p><w:tbl><w:tr><w:trPr>"
                + "<w:cantSplit/><w:jc w:val=\"center\"/></w:trPr><w:tc><w:p><w:r><w:t>A</w:t></w:r>"
                + "</w:p></w:tc></w:tr></w:tbl><w:p/></w:body></w:document>";
        String styles = "<w:styles xmlns:w=\"w\">" + DEFAULTS + NORMAL + "</w:styles>";
        String comments = "<w:comments xmlns:w=\"w\" xmlns:w14=\"x\"><w:comment w:id=\"0\" w:author=\"A\">"
                + "<w:p w14:paraId=\"12345678\">" + COMMENT_BODY.substring(5) + "</w:comment></w:comments>";
        return DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml",
                "word/_rels/document.xml.rels", "word/styles.xml", "word/comments.xml"},
                new String[] {body, RELS, styles, comments}));
    }

    private static String part(Document d, String name) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.DOCX);
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(o.toByteArray()));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if (name.equals(e.getName())) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    b.write(buf, 0, n);
                }
                return new String(b.toByteArray(), "UTF-8");
            }
        }
        return null;
    }

    @Test
    void keepsTheSourceDocumentDefaultsAndUneditedNormalStyle() throws IOException {
        String styles = part(source(), "word/styles.xml");
        assertTrue(styles.indexOf(DEFAULTS) >= 0, styles);
        assertFalse(styles.indexOf("Times New Roman") >= 0, styles);
        assertTrue(styles.indexOf(NORMAL) >= 0, styles);
    }

    @Test
    void defaultsInAnotherNamespaceAreNotRepeated() {
        assertFalse(DocxReader.wordOnly("<w:docDefaults><w14:x/></w:docDefaults>"));
        assertFalse(DocxReader.wordOnly("<w:docDefaults><w:rPr w14:a=\"1\"/></w:docDefaults>"));
        assertTrue(DocxReader.wordOnly(DEFAULTS));
    }

    @Test
    void keepsRowPropertiesUntilTheRowIsDeleted() throws IOException {
        Document d = source();
        String doc = part(d, "word/document.xml");
        assertTrue(doc.indexOf("<w:trPr><w:cantSplit/><w:jc w:val=\"center\"/></w:trPr>") >= 0, doc);
        Table t = (Table) d.get(1);
        Table more = t.insertRow(0);
        assertTrue(more.rowMarkup(0).length() == 0);
        assertTrue(more.rowMarkup(1).indexOf("cantSplit") >= 0);
    }

    @Test
    void repeatsAnUneditedCommentsOwnParagraphs() throws IOException {
        Document d = source();
        String comments = part(d, "word/comments.xml");
        assertTrue(comments.indexOf("<w:p w14:paraId=\"") >= 0, comments);
        assertTrue(comments.indexOf(COMMENT_BODY.substring(4)) >= 0, comments);
        assertFalse(comments.indexOf("12345678") >= 0, comments);
        assertNull(DocxReader.commentBody("<w:comment w:id=\"1\"/>"));
        assertNull(DocxReader.commentBody("<w:comment><w:p w14:other=\"1\"/></w:comment>"));
    }

    @Test
    void keepsAnIndentedCommentBodyWithColonsAndSpacePreserve() throws IOException {
        String p = "<w:p><w:r><w:rPr><w:u w:val=\"single\"/></w:rPr><w:t xml:space=\"preserve\">"
                + "Note: see </w:t></w:r></w:p>";
        assertEquals(p, DocxReader.commentBody("<w:comment w:id=\"0\">\n    " + p + "\n  </w:comment>"));
        assertNull(DocxReader.commentBody("<w:comment><w:p><a:x/></w:p></w:comment>"));
    }

    @Test
    void readsACommentAnchoredByItsReferenceAlone() throws IOException {
        String body = "<w:document xmlns:w=\"w\"><w:body><w:p><w:r><w:t>Hi</w:t></w:r><w:r>"
                + "<w:commentReference w:id=\"0\"/></w:r></w:p></w:body></w:document>";
        String comments = "<w:comments xmlns:w=\"w\"><w:comment w:id=\"0\" w:author=\"A\">"
                + COMMENT_BODY + "</w:comment></w:comments>";
        Document d = DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml",
                "word/_rels/document.xml.rels", "word/styles.xml", "word/comments.xml"},
                new String[] {body, RELS, "<w:styles xmlns:w=\"w\"/>", comments}));
        String written = part(d, "word/comments.xml");
        assertNotNull(written);
        assertTrue(written.indexOf("<w:annotationRef/></w:r><w:r><w:t>Note</w:t>") >= 0, written);
        assertTrue(part(d, "word/document.xml").indexOf("<w:commentReference w:id=") >= 0);
    }
}
