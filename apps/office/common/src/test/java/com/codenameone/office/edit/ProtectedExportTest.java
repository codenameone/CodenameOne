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
package com.codenameone.office.edit;

import com.codename1.impl.office.OdfCrypto;
import com.codename1.impl.office.PackageCrypto;
import com.codename1.io.EncryptedFileException;
import com.codename1.presentation.Presentation;
import com.codename1.spreadsheet.Workbook;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.Document;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A password-protected file exports encrypted with its password to every format that can carry
/// one, and is refused for the formats that cannot.
@CodenameOneTest
public class ProtectedExportTest {
    @Test
    public void protectedExportsAreEncrypted() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            PartEditor doc = PartEditors.open(PartKind.DOCUMENT, PartKind.DOCUMENT.empty());
            byte[] docx = Imports.export(doc, "docx", "pw");
            assertTrue(PackageCrypto.isEncryptedOoxml(docx));
            Document.read(new ByteArrayInputStream(docx), Document.Format.DOCX, "pw");
            assertThrows(EncryptedFileException.class,
                    () -> Document.read(new ByteArrayInputStream(docx), Document.Format.DOCX));
            assertTrue(OdfCrypto.isEncrypted(Imports.export(doc, "odt", "pw")));
            IOException md = assertThrows(IOException.class, () -> Imports.export(doc, "md", "pw"));
            assertTrue(md.getMessage().indexOf("password") >= 0);

            PartEditor sheet = PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
            byte[] xlsx = Imports.export(sheet, "xlsx", "pw");
            Workbook.read(new ByteArrayInputStream(xlsx), Workbook.Format.XLSX, "pw");
            assertTrue(OdfCrypto.isEncrypted(Imports.export(sheet, "ods", "pw")));
            assertThrows(IOException.class, () -> Imports.export(sheet, "csv", "pw"));

            PartEditor deck = PartEditors.open(PartKind.DECK, PartKind.DECK.empty());
            byte[] pptx = Imports.export(deck, "pptx", "pw");
            Presentation.read(new ByteArrayInputStream(pptx), Presentation.Format.PPT, "pw");
            assertTrue(OdfCrypto.isEncrypted(Imports.export(deck, "odp", "pw")));

            assertEquals("a/b.docx", Imports.plainPath("a/b.doc", docx));
            assertEquals("b.odt", Imports.plainPath("b.odt", docx));
        });
    }
}
