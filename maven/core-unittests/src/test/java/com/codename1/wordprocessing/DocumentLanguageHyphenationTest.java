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
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/// A document's default language reaches hyphenation: readers leave a run's language unset when
/// it equals the default, so the layout has to fall back to the paragraph style and the document.
class DocumentLanguageHyphenationTest extends UITestBase {
    private static final String TEXT = "abcdefg silbentrennung abc";
    private static final String GERMAN_LINE = "abcdefg silben-";

    private static Document roundTrip(Document d, Document.Format f) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        d.write(out, f);
        return Document.read(new ByteArrayInputStream(out.toByteArray()), f);
    }

    @Test
    void languageSetOnTheModelIsWrittenAsTheDocumentDefault() throws IOException {
        Document italianSource = docx("<w:docDefaults><w:rPrDefault><w:rPr><w:sz w:val=\"24\"/>"
                + "<w:lang w:val=\"it-IT\"/></w:rPr></w:rPrDefault></w:docDefaults>", "");
        Document german = italianSource.withLanguage("de-DE");
        assertEquals("de-DE", roundTrip(german, Document.Format.DOCX).getLanguage(),
                "the carried docDefaults must not restate the source's language");
        assertEquals("de-DE", roundTrip(german, Document.Format.ODT).getLanguage());
        Document plain = docx("", "").withLanguage("fr-FR");
        assertEquals("fr-FR", roundTrip(plain, Document.Format.DOCX).getLanguage());
        assertEquals("fr-FR", roundTrip(plain, Document.Format.ODT).getLanguage());
    }

    @Test
    void theCarriedStylesPartHoldsOnlyTheNewLanguage() throws IOException {
        Document src = docx("<w:docDefaults><w:rPrDefault><w:rPr><w:sz w:val=\"24\"/>"
                + "<w:lang w:val=\"en-US\"/></w:rPr></w:rPrDefault></w:docDefaults>", "");
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        src.withLanguage("de-DE").write(out, Document.Format.DOCX);
        String styles = stylesPart(out.toByteArray());
        org.junit.jupiter.api.Assertions.assertTrue(styles.indexOf("en-US") < 0, styles);
        org.junit.jupiter.api.Assertions.assertTrue(styles.indexOf("de-DE") >= 0, styles);
        assertEquals("de-DE", Document.read(new ByteArrayInputStream(out.toByteArray()),
                Document.Format.DOCX).getLanguage());
        // a language cleared on the model is not put back from the source's styles part
        out = new java.io.ByteArrayOutputStream();
        src.withLanguage(null).write(out, Document.Format.DOCX);
        styles = stylesPart(out.toByteArray());
        org.junit.jupiter.api.Assertions.assertTrue(styles.indexOf("en-US") < 0, styles);
        assertEquals("", Document.read(new ByteArrayInputStream(
                out.toByteArray()), Document.Format.DOCX).getLanguage());
    }

    private static String stylesPart(byte[] docx) throws IOException {
        java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new ByteArrayInputStream(docx));
        for (java.util.zip.ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if ("word/styles.xml".equals(e.getName())) {
                return new String(com.codename1.io.Util.readInputStream(z), "UTF-8");
            }
        }
        throw new IOException("no styles part");
    }

    @Test
    void germanDocxDefaultHyphenatesAsGerman() throws IOException {
        Document d = docx("<w:docDefaults><w:rPrDefault><w:rPr><w:sz w:val=\"24\"/><w:lang w:val=\"de-DE\"/></w:rPr>"
                + "</w:rPrDefault></w:docDefaults>", "");
        assertEquals("de-DE", d.getLanguage());
        assertEquals(GERMAN_LINE, firstLine(d));
        Document italian = docx("<w:docDefaults><w:rPrDefault><w:rPr><w:sz w:val=\"24\"/><w:lang w:val=\"it-IT\"/></w:rPr>"
                + "</w:rPrDefault></w:docDefaults>", "");
        assertNotEquals(GERMAN_LINE, firstLine(italian), "the default language, not English, picks the patterns");
    }

    @Test
    void germanParagraphStyleInAnItalianDocxHyphenatesAsGerman() throws IOException {
        Document d = docx("<w:docDefaults><w:rPrDefault><w:rPr><w:sz w:val=\"24\"/><w:lang w:val=\"it-IT\"/></w:rPr>"
                + "</w:rPrDefault></w:docDefaults><w:style w:type=\"paragraph\" w:styleId=\"Deutsch\"><w:name w:val=\"Deutsch\"/>"
                + "<w:rPr><w:lang w:val=\"de-DE\"/></w:rPr></w:style>",
                "<w:pStyle w:val=\"Deutsch\"/>");
        assertEquals(GERMAN_LINE, firstLine(d));
    }

    @Test
    void germanOdtDefaultStyleHyphenatesAsGerman() throws IOException {
        byte[] src = OdtDefaultWidowAndLinkTest.odt("<style:default-style style:family=\"paragraph\">"
                + "<style:text-properties fo:language=\"de\" fo:country=\"DE\"/></style:default-style>",
                "<text:p>" + TEXT + "</text:p>");
        Document d = Document.read(new ByteArrayInputStream(src), Document.Format.ODT);
        assertEquals("de-DE", d.getLanguage());
        assertEquals(GERMAN_LINE, firstLine(d));
    }

    @Test
    void markupHeadersStateTheLanguage() {
        assertEquals("de", Document.headerLanguage("---\ntitle: x\nlang: de\n---\n", "lang:"));
        assertEquals("de", Document.babelLanguage("\\usepackage[english,ngerman]{babel}"));
        assertEquals("fr-FR", Document.headerLanguage("= T\n:lang: fr-FR\n\ntext", ":lang:"));
    }

    private static Document docx(String styles, String pPr) throws IOException {
        byte[] src = DocxWidowControlTest.source("<w:p><w:pPr>" + pPr + "<w:jc w:val=\"both\"/></w:pPr><w:r><w:t>"
                + TEXT + "</w:t></w:r></w:p>", styles);
        return DocxFormatTest.read(src);
    }

    private static String firstLine(Document d) {
        DocumentLayout l = new DocumentLayout(d.withPage(DocumentLayoutTest.SMALL.withTextFlags(PageSpec.HYPHENATE)),
                DocumentLayoutTest.FIXED);
        float y = Float.NaN;
        StringBuilder out = new StringBuilder();
        for (LayoutItem it : l.getPage(0).getItems()) {
            if (it.kind == LayoutItem.TEXT && it.text.trim().length() > 0) {
                if (y != y) {
                    y = it.y;
                }
                if (it.y == y) {
                    out.append(it.text);
                }
            }
        }
        return out.toString().trim();
    }
}
