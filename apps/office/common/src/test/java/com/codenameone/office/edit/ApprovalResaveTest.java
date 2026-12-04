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
import com.codename1.io.zip.ZipArchiveOutputStream;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.Document;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.workflow.ApprovalPart;
import com.codenameone.office.workflow.SignedApproval;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// An approved document exported to DOCX or XLSX and saved again by Word or Excel, which
/// repacks it, still verifies; a changed word does not.
@CodenameOneTest
class ApprovalResaveTest {
    @Test
    void docxResavedByWordStillVerifies() throws Throwable {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document.fromString("Total due 1250 dollars\nSecond paragraph", Document.Format.TEXT)
                .write(out, Document.Format.NATIVE);
        check(PartKind.DOCUMENT, "docx", out.toByteArray(), "word/document.xml");
    }

    @Test
    void xlsxResavedByExcelStillVerifies() throws Throwable {
        Workbook wb = new Workbook();
        Sheet s = wb.addSheet("Costs");
        s.setCellValue(0, 0, "Total");
        s.setCellValue(0, 1, Double.valueOf(1250));
        s.setCellFormula(0, 2, "B1*2");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        wb.write(out, Workbook.Format.XLSX);
        check(PartKind.SHEET, "xlsx", out.toByteArray(), "xl/worksheets/sheet1.xml");
    }

    private static void check(PartKind kind, String ext, byte[] content, String main) throws Throwable {
        DocCommandsTest.onEdt(() -> {
            byte[] exported = Imports.export(PartEditors.open(kind, content), ext);
            OfficeFile f = Imports.read("a." + ext, exported);
            String record = SignedApproval.sign(DeviceIdentity.generate("mgr@o.test"), f.getRoot().getData(),
                    "approve", 0, "2026-12-04T10:00:00Z").serialize();
            byte[] approved = ApprovalPart.embed(exported, Collections.singletonList(record));

            OfficeFile back = Imports.read("b." + ext, resave(approved, main, null, null));
            assertEquals("Approved by mgr@o.test - verified",
                    SignedApproval.banner(back.getApprovals(), back.getRoot().getData()), ext);

            OfficeFile edited = Imports.read("c." + ext, resave(approved, main, "1250", "9250"));
            assertEquals(1, edited.getApprovals().size(), ext);
            String banner = SignedApproval.banner(edited.getApprovals(), edited.getRoot().getData());
            assertTrue(banner.endsWith("modified after approval"), banner);
        });
    }

    /// What a save through Word or Excel does to a package that changes no content: revision
    /// ids on every paragraph and row, attributes in another order, the custom XML part under
    /// another number, an added properties part and the entries in another order. With
    /// `from` set, one piece of text in the main part changes as well.
    private static byte[] resave(byte[] pkg, String main, String from, String to) throws Exception {
        Map<String, byte[]> parts = ZipParts.read(new ByteArrayInputStream(pkg), "test");
        Map<String, byte[]> out = new LinkedHashMap<String, byte[]>();
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            String name = e.getKey().replace("item1", "item7").replace("itemProps1", "itemProps7");
            byte[] data = e.getValue();
            if (name.endsWith(".xml") || name.endsWith(".rels")) {
                String x = new String(data, "UTF-8").replace("item1.xml", "item7.xml")
                        .replace("itemProps1", "itemProps7");
                if (name.equals(main)) {
                    x = x.replace("<w:p>", "<w:p w:rsidR=\"00A1B2C3\" w:rsidRDefault=\"00D4E5F6\">")
                            .replace("<w:p ", "<w:p w:rsidR=\"00A1B2C3\" ")
                            .replace("<w:r>", "<w:r w:rsidRPr=\"00112233\">");
                    if (from != null) {
                        assertTrue(x.indexOf(from) > 0 || !main.startsWith("word"), x);
                        x = x.replace(from, to);
                    }
                }
                data = reorderAttributes(x).getBytes("UTF-8");
            }
            out.put(name, data);
        }
        if (from != null && main.startsWith("xl")) {
            // the number may sit in the shared strings or as a cell value
            for (Map.Entry<String, byte[]> e : out.entrySet()) {
                if (e.getKey().startsWith("xl/")) {
                    e.setValue(new String(e.getValue(), "ISO-8859-1").replace(from, to).getBytes("ISO-8859-1"));
                }
            }
        }
        out.put("docProps/app.xml", "<?xml version=\"1.0\"?><Properties><Application>Microsoft Office Word</Application></Properties>".getBytes("UTF-8"));
        List<String> names = new ArrayList<String>(out.keySet());
        Collections.reverse(names);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(bytes);
        for (String n : names) {
            zip.putNextEntry(new ZipEntry(n));
            zip.write(out.get(n), 0, out.get(n).length);
            zip.closeEntry();
        }
        zip.finish();
        return bytes.toByteArray();
    }

    /// Reverses the attributes of every start tag.
    private static String reorderAttributes(String xml) {
        StringBuilder sb = new StringBuilder(xml.length());
        int i = 0;
        while (i < xml.length()) {
            int lt = xml.indexOf('<', i);
            if (lt < 0) {
                sb.append(xml.substring(i));
                break;
            }
            int gt = xml.indexOf('>', lt);
            sb.append(xml, i, lt);
            String tag = xml.substring(lt + 1, gt);
            char first = tag.length() == 0 ? '/' : tag.charAt(0);
            if (first == '/' || first == '?' || first == '!') {
                sb.append('<').append(tag).append('>');
            } else {
                boolean empty = tag.endsWith("/");
                String body = empty ? tag.substring(0, tag.length() - 1) : tag;
                List<String> tokens = new ArrayList<String>();
                int start = 0;
                boolean quoted = false;
                for (int k = 0; k < body.length(); k++) {
                    char c = body.charAt(k);
                    if (c == '"') {
                        quoted = !quoted;
                    } else if (c == ' ' && !quoted) {
                        if (k > start) {
                            tokens.add(body.substring(start, k));
                        }
                        start = k + 1;
                    }
                }
                if (start < body.length()) {
                    tokens.add(body.substring(start));
                }
                sb.append('<').append(tokens.get(0));
                for (int k = tokens.size() - 1; k > 0; k--) {
                    sb.append(' ').append(tokens.get(k));
                }
                sb.append(empty ? "/>" : ">");
            }
            i = gt + 1;
        }
        return sb.toString();
    }
}
