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
package com.codename1.impl.office;

import com.codename1.junit.UITestBase;
import com.codename1.spreadsheet.Workbook;
import com.codename1.wordprocessing.Document;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Encrypted packages LibreOffice wrote, and the shape LibreOffice needs to open ours. The
/// fixtures under `office-crypto/libreoffice` and their provenance are described in the README
/// beside them.
class LibreOfficeInteropTest extends UITestBase {
    private static final String PW = "Secret-1";

    @Test
    void readsLibreOfficeWholesomeOdt() throws IOException {
        // STORED entries with a data descriptor, and the IV in front of the cipher text
        Document d = EncryptedText.read(new ByteArrayInputStream(resource("wholesome.odt")),
                Document.Format.ODT, PW);
        String text = text(d);
        assertTrue(text.contains("Hello LibreOffice paragraph one."), text);
    }

    @Test
    void readsLibreOfficeWholesomeOds() throws IOException {
        Workbook w = Workbook.read(new ByteArrayInputStream(resource("wholesome.ods")),
                Workbook.Format.ODS, PW);
        assertEquals("=SUM(B2:B3)*2", w.getSheet(0).getCellFormula(3, 1));
        assertEquals("apple", String.valueOf(w.getSheet(0).getValueAt(1, 0)));
    }

    @Test
    void readsLibreOfficeAgileDocxAndXlsx() throws IOException {
        Document d = EncryptedText.read(new ByteArrayInputStream(resource("agile.docx")),
                Document.Format.DOCX, PW);
        assertTrue(text(d).contains("Interop Title"));
        Workbook w = Workbook.read(new ByteArrayInputStream(resource("agile.xlsx")),
                Workbook.Format.XLSX, PW);
        assertEquals("=SUM(B2:B3)*2", w.getSheet(0).getCellFormula(3, 1));
    }

    @Test
    void zipPartsReadsStoredEntriesWithADataDescriptor() throws IOException {
        Map<String, byte[]> parts = ZipParts.read(new ByteArrayInputStream(resource("wholesome.odt")),
                "OpenDocument package");
        assertEquals("application/vnd.oasis.opendocument.text",
                new String(parts.get("mimetype"), StandardCharsets.UTF_8));
        assertTrue(parts.containsKey("encrypted-package"));
        assertTrue(parts.containsKey("META-INF/manifest.xml"));
    }

    @Test
    void ourWholesomePackageHasLibreOfficesLayout() throws IOException {
        Document d = EncryptedText.read(new ByteArrayInputStream(resource("wholesome.odt")),
                Document.Format.ODT, PW);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        EncryptedText.write(d, out, Document.Format.ODT, PW);
        byte[] file = out.toByteArray();
        Map<String, byte[]> parts = ZipParts.read(new ByteArrayInputStream(file), "OpenDocument package");
        String manifest = new String(parts.get("META-INF/manifest.xml"), StandardCharsets.UTF_8);
        // LibreOffice refuses a root entry next to an encrypted-package without a media type
        assertFalse(manifest.contains("full-path=\"/\""), manifest);
        assertTrue(manifest.contains("full-path=\"encrypted-package\" manifest:media-type="
                + "\"application/vnd.oasis.opendocument.text\""), manifest);
        // XML Encryption 1.1: the cipher text starts with the IV the manifest repeats
        String ivText = attr(manifest, "manifest:initialisation-vector");
        byte[] iv = com.codename1.util.Base64.decode(ivText.getBytes(StandardCharsets.US_ASCII));
        byte[] enc = parts.get("encrypted-package");
        assertEquals(12, iv.length);
        for (int i = 0; i < iv.length; i++) {
            assertEquals(iv[i], enc[i]);
        }
        assertTrue(text(EncryptedText.read(new ByteArrayInputStream(file), Document.Format.ODT, PW))
                .contains("Hello LibreOffice paragraph one."));
    }

    private static String attr(String xml, String name) {
        int s = xml.indexOf(name + "=\"") + name.length() + 2;
        return xml.substring(s, xml.indexOf('"', s));
    }

    private static String text(Document d) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        d.write(o, Document.Format.TEXT);
        return new String(o.toByteArray(), StandardCharsets.UTF_8);
    }

    private static byte[] resource(String name) throws IOException {
        try (InputStream in = LibreOfficeInteropTest.class.getResourceAsStream("/office-crypto/libreoffice/" + name)) {
            return PackageCrypto.readAll(in);
        }
    }
}
