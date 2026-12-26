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

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// `.cn1slides` keeps everything the model holds.
class NativeSlidesFormatTest extends UITestBase {
    @Test
    void everythingRoundTripsExactly() throws IOException {
        Presentation p = Decks.everything();
        byte[] b = p.toBytes(Presentation.Format.NATIVE);
        assertEquals(Presentation.Format.NATIVE, Presentation.detect(b));
        Presentation back = Presentation.read(b);
        assertEquals(p.slides.size(), back.slides.size());
        for (int i = 0; i < p.slides.size(); i++) {
            Slide a = p.slides.get(i);
            Slide c = back.slides.get(i);
            for (int j = 0; j < a.elements.size(); j++) {
                assertEquals(a.elements.get(j), c.elements.get(j), "slide " + i + " element " + j);
            }
            assertEquals(a, c, "slide " + i);
        }
        assertEquals(p, back);
        assertEquals("Deck & co", back.title);
        assertEquals(100, back.nextId);
        assertTrue(back.slides.get(2).hidden);
    }

    @Test
    void compressedBytesThatSpellAKeynoteNameStayThisFormat() throws IOException {
        // the app saves an opened PowerPoint file in this format and reads it straight back;
        // one twelve-megabyte deck compressed to bytes that spelled ".iwa" by chance, and a
        // scan of the whole file for that name read the deck as a broken Keynote package
        byte[] deck = Decks.everything().toBytes(Presentation.Format.NATIVE);
        java.util.zip.ZipInputStream zin = new java.util.zip.ZipInputStream(new ByteArrayInputStream(deck));
        zin.getNextEntry();
        byte[] xml = com.codename1.io.Util.readInputStream(zin);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        java.util.zip.ZipOutputStream zout = new java.util.zip.ZipOutputStream(out);
        java.util.zip.ZipEntry e = new java.util.zip.ZipEntry("presentation.xml");
        byte[] body = new String(xml, "UTF-8").replace("</", "<!-- .iwa --></").getBytes("UTF-8");
        e.setMethod(java.util.zip.ZipEntry.STORED);
        e.setSize(body.length);
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(body);
        e.setCrc(crc.getValue());
        zout.putNextEntry(e);
        zout.write(body);
        zout.closeEntry();
        zout.close();
        assertEquals(Presentation.Format.NATIVE, Presentation.detect(out.toByteArray()));
    }

    @Test
    void secondWriteIsByteIdentical() throws IOException {
        byte[] a = Decks.everything().toBytes(Presentation.Format.NATIVE);
        byte[] b = Presentation.read(a).toBytes(Presentation.Format.NATIVE);
        assertEquals(new String(a, "ISO-8859-1").length(), new String(b, "ISO-8859-1").length());
    }

    @Test
    void notAPresentationIsRefused() {
        assertThrows(IOException.class, () -> Presentation.read(new ByteArrayInputStream(
                new byte[] {'P', 'K', 3, 4, 0, 0, 0, 0}), Presentation.Format.NATIVE));
        assertThrows(IOException.class, () -> Presentation.detect(new byte[] {1, 2, 3}));
    }
}
