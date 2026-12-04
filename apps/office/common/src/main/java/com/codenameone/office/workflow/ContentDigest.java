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
package com.codenameone.office.workflow;

import com.codename1.impl.xml.XmlScanner;
import com.codename1.security.Hash;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/// A digest of what a document says rather than of how its bytes are packed, so an approval
/// survives a save through Word or Excel. The content is serialized deterministically and
/// hashed: a spreadsheet as the value or formula of every used cell, sheet by sheet; a
/// document or deck as the XML of its model with attributes sorted and identifiers,
/// revision ids and timestamps dropped, and every embedded binary (an image) as its own
/// SHA-256. Package order, the `customXml` and `docProps` parts and whitespace between
/// elements never reach the digest.
public final class ContentDigest {
    private ContentDigest() {
    }

    /// The content digest of a part's internal bytes, lower-case hexadecimal.
    ///
    /// #### Parameters
    ///
    /// - `data`: the bytes the editor holds
    ///
    /// #### Returns
    ///
    /// the digest; for bytes that are not a package, the SHA-256 of the bytes
    public static String of(byte[] data) {
        try {
            return Hash.toHex(Hash.sha256(canonical(data).getBytes("UTF-8")));
        } catch (UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible.getMessage()); //NOPMD PreserveStackTrace - UTF-8 is always present
        }
    }

    /// The text [#of] hashes, for diagnostics and tests.
    ///
    /// #### Parameters
    ///
    /// - `data`: the bytes the editor holds
    ///
    /// #### Returns
    ///
    /// the canonical serialization
    public static String canonical(byte[] data) {
        Map<String, byte[]> parts = unzip(data);
        if (parts.isEmpty()) {
            return "raw\n" + Hash.toHex(Hash.sha256(data));
        }
        if (parts.containsKey("xl/workbook.xml")) {
            String sheet = sheet(data);
            if (sheet != null) {
                return sheet;
            }
        }
        StringBuilder out = new StringBuilder("model\n");
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            String name = e.getKey();
            if (ignored(name)) {
                continue;
            }
            out.append("part ").append(name).append('\n');
            if (!(name.endsWith(".xml") || name.endsWith(".rels")) || !xml(e.getValue(), out)) {
                out.append(Hash.toHex(Hash.sha256(e.getValue())));
            }
            out.append('\n');
        }
        return out.toString();
    }

    private static boolean ignored(String name) {
        return name.startsWith("customXml/") || name.startsWith("docProps/") || "original.docx".equals(name)
                || name.endsWith("/");
    }

    private static Map<String, byte[]> unzip(byte[] data) {
        Map<String, byte[]> parts = new TreeMap<String, byte[]>();
        if (data == null || data.length < 4 || data[0] != 'P' || data[1] != 'K') {
            return parts;
        }
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry e = zin.getNextEntry();
            while (e != null) {
                parts.put(e.getName(), entry(zin));
                e = zin.getNextEntry();
            }
        } catch (IOException notAPackage) {
            parts.clear();
        }
        return parts;
    }

    /// Reads one entry; `Util.readInputStream` would close the archive with it.
    private static byte[] entry(ZipInputStream zin) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n = zin.read(buf);
        while (n > 0) {
            out.write(buf, 0, n);
            n = zin.read(buf);
        }
        return out.toByteArray();
    }

    private static String sheet(byte[] data) {
        Workbook wb;
        try {
            wb = Workbook.read(new ByteArrayInputStream(data), Workbook.Format.XLSX);
        } catch (IOException bad) {
            return null;
        }
        StringBuilder out = new StringBuilder("sheet\n");
        for (int i = 0; i < wb.getSheetCount(); i++) {
            Sheet s = wb.getSheet(i);
            out.append("tab ").append(clean(s.getName())).append('\n');
            int rows = s.getUsedRowCount();
            int cols = s.getUsedColumnCount();
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    String f = s.getCellFormula(r, c);
                    String v = f != null && f.length() > 0 ? "=" + f : value(s.getCellValue(r, c));
                    if (v != null && v.length() > 0) {
                        out.append(r).append(',').append(c).append('\t').append(clean(v)).append('\n');
                    }
                }
            }
        }
        return out.toString();
    }

    private static String value(Object o) {
        if (o == null) {
            return null;
        }
        if (o instanceof Number) {
            double d = ((Number) o).doubleValue();
            if (d == Math.floor(d) && !Double.isInfinite(d) && Math.abs(d) < 1e15) {
                return "n" + (long) d;
            }
            return "n" + d;
        }
        if (o instanceof Boolean) {
            return "b" + o;
        }
        String s = o.toString();
        return s.length() == 0 ? null : "s" + s;
    }

    /// Writes the XML canonically: element names with prefixes, attributes sorted with the
    /// volatile ones left out, text that is not only whitespace.
    private static boolean xml(byte[] part, StringBuilder out) {
        StringBuilder sb = new StringBuilder();
        try {
            XmlScanner x = new XmlScanner(new ByteArrayInputStream(part));
            for (int ev = x.next(); ev != XmlScanner.EOF; ev = x.next()) {
                if (ev == XmlScanner.START) {
                    sb.append('<').append(x.qname);
                    List<String> attrs = new ArrayList<String>();
                    for (int i = 0; i < x.attrCount(); i++) {
                        String n = x.attrName(i);
                        if (!volatileAttribute(n)) {
                            attrs.add(n + "=\"" + clean(x.attrValue(i)) + '"');
                        }
                    }
                    Collections.sort(attrs);
                    for (String a : attrs) {
                        sb.append(' ').append(a);
                    }
                    sb.append('>');
                } else if (ev == XmlScanner.END) {
                    sb.append("</").append(x.qname).append('>');
                } else if (ev == XmlScanner.TEXT && x.text.trim().length() > 0) {
                    sb.append(clean(x.text));
                }
            }
        } catch (IOException bad) {
            return false;
        }
        out.append(sb);
        return true;
    }

    private static boolean volatileAttribute(String qname) {
        int colon = qname.indexOf(':');
        String n = colon < 0 ? qname : qname.substring(colon + 1);
        return "id".equals(n) || "next".equals(n) || n.startsWith("rsid") || "paraId".equals(n)
                || "textId".equals(n) || "created".equals(n) || "modified".equals(n) || "date".equals(n)
                || qname.startsWith("xmlns") || "version".equals(n);
    }

    private static String clean(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            out.append(c == '\t' || c == '\n' || c == '\r' || c == '<' || c == '"' ? ' ' : c);
        }
        return out.toString();
    }
}
