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
package com.codenameone.office.edit;

import com.codename1.impl.office.ZipParts;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.Util;
import com.codename1.io.zip.ZipArchiveOutputStream;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.storage.LocalStorageProvider;
import com.codenameone.office.workflow.ApprovalPart;
import com.codenameone.office.workflow.SignedApproval;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Signed approvals written into a saved DOCX or XLSX as a custom XML part and read back on open.
@CodenameOneTest
class ApprovalExportTest {
    private static final String FOREIGN = "<?xml version=\"1.0\"?><b:Sources xmlns:b=\"urn:foreign\">keep</b:Sources>";

    @Test
    void docxCarriesApprovals() throws Throwable {
        roundTrip(PartKind.DOCUMENT, "docx", "word/document.xml", "word/_rels/document.xml.rels");
    }

    @Test
    void xlsxCarriesApprovals() throws Throwable {
        roundTrip(PartKind.SHEET, "xlsx", "xl/workbook.xml", "xl/_rels/workbook.xml.rels");
    }

    private static void roundTrip(PartKind kind, String ext, String main, String mainRels) throws Throwable {
        DocCommandsTest.onEdt(() -> {
            byte[] src = withForeignItem(Imports.export(PartEditors.open(kind, kind.empty()), ext), mainRels);
            String d = FileSystemStorage.getInstance().getAppHomePath() + "apx-" + ext + System.nanoTime() + "/";
            FileSystemStorage.getInstance().mkdir(d);
            String path = d + "file." + ext;
            store(path, src);
            OfficeFile f = Imports.read(path, src);
            assertTrue(f.getApprovals().isEmpty());
            byte[] approved = f.getRoot().getData();
            String record = SignedApproval.sign(DeviceIdentity.generate("mgr@o.test"), approved, "approve", 0,
                    "2026-12-04T10:00:00Z").serialize();
            f.addApproval(record);

            PartEditor ed = PartEditors.open(kind, approved, f.getMarkup());
            SaveTarget t = new SaveTarget(new LocalStorageProvider(d + "store/"), path, kind, ext);
            t.setSource(src);
            t.setApprovals(f);
            t.save(ed, "file", null);
            byte[] saved = load(path);

            Map<String, byte[]> parts = ZipParts.read(new ByteArrayInputStream(saved), "test");
            // the untouched custom XML part survives, ours takes the next free number
            assertArrayEquals(FOREIGN.getBytes("UTF-8"), parts.get("customXml/item1.xml"), ext);
            assertNotNull(parts.get("customXml/item2.xml"), ext);
            assertNotNull(parts.get("customXml/itemProps2.xml"), ext);
            assertNotNull(parts.get("customXml/_rels/item2.xml.rels"), ext);
            assertTrue(new String(parts.get(mainRels), "UTF-8").indexOf("../customXml/item2.xml") > 0, ext);
            assertTrue(new String(parts.get("[Content_Types].xml"), "UTF-8").indexOf("/customXml/itemProps2.xml") > 0);
            assertNotNull(parts.get(main));

            OfficeFile back = Imports.read(path, saved);
            assertEquals(Arrays.asList(record), back.getApprovals(), ext);
            assertEquals("Approved by mgr@o.test - verified",
                    SignedApproval.banner(back.getApprovals(), back.getRoot().getData()), ext);

            // a second save replaces the part instead of adding another
            byte[] again = ApprovalPart.embed(saved, back.getApprovals());
            Map<String, byte[]> twice = ZipParts.read(new ByteArrayInputStream(again), "test");
            assertEquals(null, twice.get("customXml/item3.xml"));
            assertEquals(Arrays.asList(record), ApprovalPart.extract(again));
            // and no records leaves only the foreign part
            byte[] none = ApprovalPart.embed(saved, java.util.Collections.<String>emptyList());
            Map<String, byte[]> left = ZipParts.read(new ByteArrayInputStream(none), "test");
            assertEquals(null, left.get("customXml/item2.xml"));
            assertEquals(null, left.get("customXml/itemProps2.xml"));
            assertNotNull(left.get("customXml/item1.xml"));
            assertTrue(new String(left.get(mainRels), "UTF-8").indexOf("item2.xml") < 0);
        });
    }

    /// The package with an unrelated custom XML part, referenced from the main part.
    private static byte[] withForeignItem(byte[] pkg, String mainRels) throws Exception {
        Map<String, byte[]> parts = new LinkedHashMap<String, byte[]>(
                ZipParts.read(new ByteArrayInputStream(pkg), "test"));
        parts.put("customXml/item1.xml", FOREIGN.getBytes("UTF-8"));
        String rels = parts.get(mainRels) == null
                ? "<?xml version=\"1.0\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"></Relationships>"
                : new String(parts.get(mainRels), "UTF-8");
        int end = rels.lastIndexOf("</Relationships>");
        rels = rels.substring(0, end) + "<Relationship Id=\"rIdForeign\" Type=\"" + ApprovalPart.RELATIONSHIP
                + "\" Target=\"../customXml/item1.xml\"/>" + rels.substring(end);
        parts.put(mainRels, rels.getBytes("UTF-8"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(out);
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            zip.putNextEntry(new ZipEntry(e.getKey()));
            zip.write(e.getValue(), 0, e.getValue().length);
            zip.closeEntry();
        }
        zip.finish();
        return out.toByteArray();
    }

    private static byte[] load(String path) throws Exception {
        try (InputStream in = FileSystemStorage.getInstance().openInputStream(path)) {
            return Util.readInputStream(in);
        }
    }

    private static void store(String path, byte[] data) throws Exception {
        try (OutputStream out = FileSystemStorage.getInstance().openOutputStream(path)) {
            out.write(data);
        }
    }
}
