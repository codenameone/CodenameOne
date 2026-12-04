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

import com.codename1.impl.office.ZipParts;
import com.codename1.io.zip.ZipArchiveOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;

/// Signed approval records as an OOXML custom XML part. Word and Excel keep a
/// `customXml/itemN.xml` part they do not understand when the package's root
/// relationships reference it, so the records survive a round trip through Office.
/// Each record is written, escaped, as one `approval` element.
public final class ApprovalPart {
    /// The namespace of the part's root element.
    public static final String NAMESPACE = "urn:codenameone:office:approvals:1";
    /// The relationship type that references a custom XML part.
    public static final String RELATIONSHIP =
            "http://schemas.openxmlformats.org/officeDocument/2006/relationships/customXml";
    private static final String PROPS_RELATIONSHIP =
            "http://schemas.openxmlformats.org/officeDocument/2006/relationships/customXmlProps";
    private static final String PROPS_TYPE = "application/vnd.openxmlformats-officedocument.customXmlProperties+xml";
    private static final String CT = "[Content_Types].xml";
    private static final String REL_ID = "rIdCn1Approvals";
    private static final String RELS_HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">";

    private ApprovalPart() {
    }

    /// The part's XML for these records.
    ///
    /// #### Parameters
    ///
    /// - `records`: lines `SignedApproval.serialize` wrote
    ///
    /// #### Returns
    ///
    /// the XML text
    public static String toXml(List<String> records) {
        StringBuilder out = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n");
        out.append("<approvals xmlns=\"").append(NAMESPACE).append("\">\n");
        for (String r : records) {
            out.append("<approval>");
            for (int i = 0; i < r.length(); i++) {
                char c = r.charAt(i);
                switch (c) {
                    case '&':
                        out.append("&amp;");
                        break;
                    case '<':
                        out.append("&lt;");
                        break;
                    case '>':
                        out.append("&gt;");
                        break;
                    case '\t':
                        out.append("&#9;");
                        break;
                    default:
                        out.append(c);
                }
            }
            out.append("</approval>\n");
        }
        return out.append("</approvals>\n").toString();
    }

    /// The records in a part [#toXml] wrote; anything else in it is ignored.
    ///
    /// #### Parameters
    ///
    /// - `xml`: the part's text
    ///
    /// #### Returns
    ///
    /// the records
    public static List<String> fromXml(String xml) {
        List<String> out = new ArrayList<String>();
        int at = 0;
        while (true) {
            int open = xml.indexOf("<approval>", at);
            if (open < 0) {
                return out;
            }
            int close = xml.indexOf("</approval>", open);
            if (close < 0) {
                return out;
            }
            out.add(unescape(xml.substring(open + 10, close)));
            at = close + 11;
        }
    }

    /// The approval records a DOCX or XLSX package carries, read from whichever
    /// `customXml/itemN.xml` part has this namespace; Word and Excel renumber the
    /// items when they save, so the part is found by its content, never its name.
    ///
    /// #### Parameters
    ///
    /// - `pkg`: the package bytes
    ///
    /// #### Returns
    ///
    /// the records, empty when the package carries none or is not a package
    public static List<String> extract(byte[] pkg) {
        List<String> out = new ArrayList<String>();
        if (!isZip(pkg)) {
            return out;
        }
        try {
            Map<String, byte[]> parts = ZipParts.read(new ByteArrayInputStream(pkg), "office package");
            for (Map.Entry<String, byte[]> e : parts.entrySet()) {
                if (isOurs(e.getKey(), e.getValue())) {
                    out.addAll(fromXml(utf8(e.getValue())));
                }
            }
        } catch (IOException e) {
            return out;
        }
        return out;
    }

    /// Writes the records into a DOCX or XLSX package as a custom XML part with its
    /// properties part, relationships and content types, replacing any approval part it
    /// already carries. Other custom XML parts are kept as they are. With no records the
    /// approval part is only removed.
    ///
    /// #### Parameters
    ///
    /// - `pkg`: the package bytes
    /// - `records`: the serialized records
    ///
    /// #### Returns
    ///
    /// the new package, or `pkg` itself when it is not a package
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the package cannot be read or written
    public static byte[] embed(byte[] pkg, List<String> records) throws IOException {
        if (!isZip(pkg)) {
            return pkg;
        }
        Map<String, byte[]> parts = new LinkedHashMap<String, byte[]>(
                ZipParts.read(new ByteArrayInputStream(pkg), "office package"));
        removeOurs(parts);
        if (records == null || records.isEmpty()) {
            return zip(parts);
        }
        String mainRels = parts.containsKey("xl/workbook.xml") ? "xl/_rels/workbook.xml.rels"
                : "word/_rels/document.xml.rels";
        int n = 1;
        while (parts.containsKey("customXml/item" + n + ".xml")
                || parts.containsKey("customXml/itemProps" + n + ".xml")) {
            n++;
        }
        String item = "customXml/item" + n + ".xml";
        String props = "customXml/itemProps" + n + ".xml";
        parts.put(item, bytes(toXml(records)));
        parts.put(props, bytes("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>\n"
                + "<ds:datastoreItem ds:itemID=\"{" + itemId(records) + "}\" "
                + "xmlns:ds=\"http://schemas.openxmlformats.org/officeDocument/2006/customXml\">"
                + "<ds:schemaRefs><ds:schemaRef ds:uri=\"" + NAMESPACE + "\"/></ds:schemaRefs>"
                + "</ds:datastoreItem>"));
        parts.put("customXml/_rels/item" + n + ".xml.rels", bytes(RELS_HEAD
                + "<Relationship Id=\"rId1\" Type=\"" + PROPS_RELATIONSHIP + "\" Target=\"itemProps" + n
                + ".xml\"/></Relationships>"));
        String rel = "<Relationship Id=\"" + REL_ID + "\" Type=\"" + RELATIONSHIP + "\" Target=\"../" + item
                + "\"/>";
        byte[] relsData = parts.get(mainRels);
        String rels = relsData == null ? RELS_HEAD + "</Relationships>" : utf8(relsData);
        int end = rels.lastIndexOf("</Relationships>");
        if (end < 0) {
            throw new IOException("Damaged relationships: " + mainRels);
        }
        parts.put(mainRels, bytes(rels.substring(0, end) + rel + rels.substring(end)));
        byte[] ctData = parts.get(CT);
        if (ctData == null) {
            throw new IOException("Not an Office Open XML package");
        }
        String ct = utf8(ctData);
        StringBuilder add = new StringBuilder();
        add.append("<Override PartName=\"/").append(props).append("\" ContentType=\"").append(PROPS_TYPE)
                .append("\"/>");
        if (ct.indexOf("Extension=\"xml\"") < 0) {
            add.append("<Override PartName=\"/").append(item).append("\" ContentType=\"application/xml\"/>");
        }
        int typesEnd = ct.lastIndexOf("</Types>");
        if (typesEnd < 0) {
            throw new IOException("Damaged content types");
        }
        parts.put(CT, bytes(ct.substring(0, typesEnd) + add + ct.substring(typesEnd)));
        return zip(parts);
    }

    private static boolean isZip(byte[] d) {
        return d != null && d.length > 4 && d[0] == 'P' && d[1] == 'K';
    }

    private static boolean isOurs(String name, byte[] data) {
        if (!name.startsWith("customXml/item") || name.startsWith("customXml/itemProps")
                || !name.endsWith(".xml") || name.indexOf('/', 10) >= 0) {
            return false;
        }
        String head = utf8(data);
        int root = head.indexOf("<approvals");
        return root >= 0 && head.indexOf(NAMESPACE, root) >= 0;
    }

    private static void removeOurs(Map<String, byte[]> parts) {
        List<String> gone = new ArrayList<String>();
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            if (isOurs(e.getKey(), e.getValue())) {
                String name = e.getKey();
                gone.add(name);
                String relsName = "customXml/_rels/" + name.substring(10) + ".rels";
                byte[] rels = parts.get(relsName);
                if (rels != null) {
                    gone.add(relsName);
                    String target = attribute(utf8(rels), "Target");
                    if (target != null) {
                        gone.add("customXml/" + target);
                    }
                }
            }
        }
        if (gone.isEmpty()) {
            return;
        }
        for (String g : gone) {
            parts.remove(g);
        }
        List<String> keys = new ArrayList<String>(parts.keySet());
        for (String k : keys) {
            if (k.endsWith(".rels") || CT.equals(k)) {
                String xml = utf8(parts.get(k));
                String cut = xml;
                for (String g : gone) {
                    // content types name "/customXml/x", relationships "../customXml/x"
                    cut = dropElements(cut, "/" + g + "\"");
                }
                if (!cut.equals(xml)) {
                    parts.put(k, bytes(cut));
                }
            }
        }
    }

    /// Removes every element whose text contains `marker`.
    private static String dropElements(String xml, String marker) {
        String out = xml;
        int at = out.indexOf(marker);
        while (at >= 0) {
            int start = out.lastIndexOf('<', at);
            int end = out.indexOf('>', at);
            if (start < 0 || end < 0) {
                return out;
            }
            out = out.substring(0, start) + out.substring(end + 1);
            at = out.indexOf(marker, start);
        }
        return out;
    }

    private static String attribute(String xml, String name) {
        int at = xml.indexOf(name + "=\"");
        if (at < 0) {
            return null;
        }
        int from = at + name.length() + 2;
        int end = xml.indexOf('"', from);
        return end < 0 ? null : xml.substring(from, end);
    }

    /// A stable identifier for the item, derived from the records so a resave of the same
    /// approvals writes the same package.
    private static String itemId(List<String> records) {
        String h = SignedApproval.hash(bytes(toXml(records)));
        return h.substring(0, 8) + "-" + h.substring(8, 12) + "-" + h.substring(12, 16) + "-"
                + h.substring(16, 20) + "-" + h.substring(20, 32);
    }

    private static byte[] bytes(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8", e);
        }
    }

    private static String utf8(byte[] b) {
        try {
            return new String(b, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8", e);
        }
    }

    private static byte[] zip(Map<String, byte[]> parts) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(out);
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            byte[] d = e.getValue();
            zip.putNextEntry(new ZipEntry(e.getKey()));
            zip.write(d, 0, d.length);
            zip.closeEntry();
        }
        zip.finish();
        return out.toByteArray();
    }


    private static String unescape(String s) {
        StringBuilder out = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '&') {
                int semi = s.indexOf(';', i);
                String e = semi < 0 ? "" : s.substring(i + 1, semi);
                if ("amp".equals(e)) {
                    out.append('&');
                } else if ("lt".equals(e)) {
                    out.append('<');
                } else if ("gt".equals(e)) {
                    out.append('>');
                } else if ("#9".equals(e)) {
                    out.append('\t');
                } else {
                    out.append(c);
                    i++;
                    continue;
                }
                i = semi + 1;
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }
}
