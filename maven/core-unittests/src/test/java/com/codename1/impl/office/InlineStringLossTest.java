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
package com.codename1.impl.office;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// The loss check reads an inline string written back as a shared string of the same text
/// as no loss, and still names one whose text went missing.
class InlineStringLossTest {
    private static final String NS = "xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"";
    private static final String CT = "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
            + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-"
            + "officedocument.spreadsheetml.worksheet+xml\"/><Override PartName=\"/xl/sharedStrings.xml\" "
            + "ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml\"/></Types>";

    private static byte[] zip(String sheet, String shared) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        put(zip, "[Content_Types].xml", CT);
        put(zip, "xl/worksheets/sheet1.xml", "<worksheet " + NS + "><sheetData><row r=\"1\">" + sheet
                + "</row></sheetData></worksheet>");
        put(zip, "xl/sharedStrings.xml", "<sst " + NS + "><si><t>" + shared + "</t></si></sst>");
        zip.close();
        return bytes.toByteArray();
    }

    private static void put(ZipOutputStream zip, String name, String body) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(body.getBytes("UTF-8"));
        zip.closeEntry();
    }

    @Test
    void sameTextAsSharedStringIsNoLoss() throws IOException {
        byte[] src = zip("<c r=\"A1\" t=\"inlineStr\"><is><t>Hello &amp; bye</t></is></c>", "Other");
        byte[] out = zip("<c r=\"A1\" t=\"s\"><v>0</v></c>", "Hello &amp; bye");
        List<String> lost = PackagePassthrough.losses(src, out);
        assertTrue(lost.isEmpty(), lost.toString());
    }

    @Test
    void differentTextIsStillNamed() throws IOException {
        byte[] src = zip("<c r=\"A1\" t=\"inlineStr\"><is><t>Hello</t></is></c>", "Other");
        byte[] out = zip("<c r=\"A1\" t=\"s\"><v>0</v></c>", "Goodbye");
        List<String> lost = PackagePassthrough.losses(src, out);
        assertTrue(lost.toString().indexOf("is") >= 0, lost.toString());
    }
}
