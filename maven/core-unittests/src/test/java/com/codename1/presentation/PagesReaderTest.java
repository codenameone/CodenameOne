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
package com.codename1.presentation;

import com.codename1.presentation.KeynoteReaderTest.Archive;
import com.codename1.presentation.KeynoteReaderTest.Pb;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.Paragraph;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A Pages document read as a word processing document: its body storage, not its text boxes.
class PagesReaderTest {
    private static byte[] pages(Archive a) throws IOException {
        Map<String, byte[]> e = new LinkedHashMap<String, byte[]>();
        e.put("Index/Document.iwa", KeynoteReaderTest.iwa(a.raw()));
        e.put("preview.jpg", KeynoteReaderTest.THUMB);
        return KeynoteReaderTest.zip(e);
    }

    private static Document read(byte[] data) throws IOException {
        return Document.read(new ByteArrayInputStream(data), Document.Format.PAGES);
    }

    @Test
    void readsTheBodyWithItsFormattingAndSkipsTextBoxes() throws IOException {
        Archive a = new Archive();
        // a text box (kind 3) longer than the body must not be taken for it
        a.add(50, 2001, new Pb().v(1, 3).s(3, "A text box whose text is longer than the body is"));
        // the body (kind 0, the default): two paragraphs, the first word bold, and an anchored
        // picture's U+FFFC placeholder in the second
        a.add(51, 2001, new Pb().s(3, "Hello world\nSecond\ufffc line").m(8,
                new Pb().m(1, new Pb().v(1, 0).ref(2, 61)).m(1, new Pb().v(1, 5))));
        a.add(61, 2021, new Pb().m(11, new Pb().v(1, 1).f(3, 20)));
        Document d = read(pages(a));
        assertEquals(2, d.blocks.size());
        Paragraph p0 = (Paragraph) d.blocks.get(0);
        assertEquals("Hello world", p0.text.toString());
        assertTrue(p0.text.runStyle(0).bold);
        assertEquals(20f, p0.text.runStyle(0).size, 0.01);
        assertEquals("Second line", ((Paragraph) d.blocks.get(1)).text.toString());
    }

    @Test
    void aParagraphStartingInHebrewIsRightToLeft() throws IOException {
        Archive a = new Archive();
        a.add(51, 2001, new Pb().s(3, "\u05e9\u05dc\u05d5\u05dd world\nHello"));
        Document d = read(pages(a));
        assertTrue(((Paragraph) d.blocks.get(0)).rtl);
        assertFalse(((Paragraph) d.blocks.get(1)).rtl);
    }

    @Test
    void aPackageWithNoArchivesIsRefused() throws IOException {
        Map<String, byte[]> e = new LinkedHashMap<String, byte[]>();
        e.put("index.xml", new byte[] {'<', 'x', '/', '>'});
        IOException ex = assertThrows(IOException.class, () -> read(KeynoteReaderTest.zip(e)));
        assertTrue(ex.getMessage().contains("older than 2013"), ex.getMessage());
    }

    @Test
    void writingPagesIsRefused() {
        assertThrows(IOException.class, () -> new Document().write(new java.io.ByteArrayOutputStream(),
                Document.Format.PAGES));
    }
}
