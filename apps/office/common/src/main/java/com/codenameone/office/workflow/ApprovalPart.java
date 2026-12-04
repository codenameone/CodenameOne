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

import java.util.ArrayList;
import java.util.List;

/// Signed approval records as an OOXML custom XML part. Word and Excel keep a
/// `customXml/itemN.xml` part they do not understand when the package's root
/// relationships reference it, so the records survive a round trip through Office.
/// Each record is written, escaped, as one `approval` element.
public final class ApprovalPart {
    /// The part name the records are written to.
    public static final String PART = "customXml/item-cn1approvals.xml";
    /// The namespace of the part's root element.
    public static final String NAMESPACE = "urn:codenameone:office:approvals:1";
    /// The relationship type that references a custom XML part.
    public static final String RELATIONSHIP =
            "http://schemas.openxmlformats.org/officeDocument/2006/relationships/customXml";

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

    /// The relationship element to add to `_rels/.rels`.
    ///
    /// #### Parameters
    ///
    /// - `id`: a relationship id not yet used in that file
    ///
    /// #### Returns
    ///
    /// the element
    public static String relationship(String id) {
        return "<Relationship Id=\"" + id + "\" Type=\"" + RELATIONSHIP + "\" Target=\"" + PART + "\"/>";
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
