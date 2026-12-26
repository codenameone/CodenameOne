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
package com.codename1.wordprocessing;

import com.codename1.impl.office.XmlText;
import com.codename1.impl.xml.XmlScanner;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Reads and writes math trees as Office Math (OMML) for DOCX and writes them as MathML for
/// OpenDocument.
final class MathXml {
    static final String OMML_NS = "http://schemas.openxmlformats.org/officeDocument/2006/math";

    private MathXml() {
    }

    // ------------------------------------------------------------------ OMML out

    static void omml(StringBuilder b, Equation e) {
        if (e.display) {
            b.append("<m:oMathPara>");
        }
        b.append("<m:oMath>");
        omml(b, e.tree());
        b.append("</m:oMath>");
        if (e.display) {
            b.append("</m:oMathPara>");
        }
    }

    private static void val(StringBuilder b, String tag, String v) {
        b.append("<m:").append(tag).append(" m:val=\"");
        XmlText.escape(b, v);
        b.append("\"/>");
    }

    private static void slot(StringBuilder b, String tag, MathNode n) {
        b.append("<m:").append(tag).append('>');
        omml(b, n);
        b.append("</m:").append(tag).append('>');
    }

    private static void omml(StringBuilder b, MathNode n) {
        switch (n.kind) {
            case MathNode.ROW:
                for (int i = 0; i < n.childCount(); i++) {
                    omml(b, n.child(i));
                }
                break;
            case MathNode.RUN:
            case MathNode.TEXT:
                b.append("<m:r>");
                if (n.kind == MathNode.TEXT) {
                    b.append("<m:rPr><m:nor/></m:rPr>");
                }
                b.append("<m:t xml:space=\"preserve\">");
                XmlText.escape(b, n.text);
                b.append("</m:t></m:r>");
                break;
            case MathNode.FRAC:
                b.append("<m:f>");
                slot(b, "num", n.child(0));
                slot(b, "den", n.child(1));
                b.append("</m:f>");
                break;
            case MathNode.ROOT:
                b.append("<m:rad>");
                if (n.child(1).isEmpty()) {
                    b.append("<m:radPr><m:degHide m:val=\"1\"/></m:radPr><m:deg/>");
                } else {
                    slot(b, "deg", n.child(1));
                }
                slot(b, "e", n.child(0));
                b.append("</m:rad>");
                break;
            case MathNode.SUP:
                b.append("<m:sSup>");
                slot(b, "e", n.child(0));
                slot(b, "sup", n.child(1));
                b.append("</m:sSup>");
                break;
            case MathNode.SUB:
                b.append("<m:sSub>");
                slot(b, "e", n.child(0));
                slot(b, "sub", n.child(1));
                b.append("</m:sSub>");
                break;
            case MathNode.SUBSUP:
                b.append("<m:sSubSup>");
                slot(b, "e", n.child(0));
                slot(b, "sub", n.child(1));
                slot(b, "sup", n.child(2));
                b.append("</m:sSubSup>");
                break;
            case MathNode.NARY:
                b.append("<m:nary><m:naryPr>");
                val(b, "chr", n.text);
                if (n.child(0).isEmpty()) {
                    val(b, "subHide", "1");
                }
                if (n.child(1).isEmpty()) {
                    val(b, "supHide", "1");
                }
                b.append("</m:naryPr>");
                slot(b, "sub", n.child(0));
                slot(b, "sup", n.child(1));
                slot(b, "e", n.child(2));
                b.append("</m:nary>");
                break;
            case MathNode.DELIM:
                b.append("<m:d><m:dPr>");
                val(b, "begChr", n.text.length() > 0 ? n.text.substring(0, 1) : "(");
                val(b, "endChr", n.text.length() > 1 ? n.text.substring(1, 2) : ")");
                b.append("</m:dPr>");
                slot(b, "e", n.child(0));
                b.append("</m:d>");
                break;
            case MathNode.MATRIX: {
                int cols = MathLinear.columns(n);
                b.append("<m:m>");
                for (int i = 0; i < n.childCount(); i++) {
                    if (i % cols == 0) {
                        b.append(i == 0 ? "<m:mr>" : "</m:mr><m:mr>");
                    }
                    slot(b, "e", n.child(i));
                }
                b.append("</m:mr></m:m>");
                break;
            }
            case MathNode.ACCENT:
                b.append("<m:acc><m:accPr>");
                val(b, "chr", n.text);
                b.append("</m:accPr>");
                slot(b, "e", n.child(0));
                b.append("</m:acc>");
                break;
            default:
                break;
        }
    }

    // ------------------------------------------------------------------ OMML in

    /// Reads the element the scanner stands on (`oMath` or `oMathPara`) through its end.
    static MathNode readOmml(XmlScanner x) throws IOException {
        return children(x);
    }

    private static MathNode collapse(List<MathNode> out) {
        if (out.size() == 1) {
            return out.get(0);
        }
        return MathNode.row(out.toArray(new MathNode[out.size()]));
    }

    private static MathNode children(XmlScanner x) throws IOException {
        List<MathNode> out = new ArrayList<MathNode>();
        for (int ev = x.next(); ev != XmlScanner.END; ev = x.next()) {
            if (ev == XmlScanner.EOF) {
                throw new IOException("Truncated equation");
            }
            if (ev == XmlScanner.START) {
                MathNode n = element(x);
                if (n != null) {
                    out.add(n);
                }
            }
        }
        return collapse(out);
    }

    private static MathNode run(XmlScanner x) throws IOException {
        StringBuilder t = new StringBuilder();
        boolean normal = false;
        int depth = 1;
        while (depth > 0) {
            int ev = x.next();
            if (ev == XmlScanner.EOF) {
                throw new IOException("Truncated equation");
            }
            if (ev == XmlScanner.END) {
                depth--;
            } else if (ev == XmlScanner.START) {
                if ("t".equals(x.name)) {
                    t.append(x.elementText());
                } else {
                    if ("nor".equals(x.name)) {
                        normal = true;
                    }
                    depth++;
                }
            }
        }
        return new MathNode(normal ? MathNode.TEXT : MathNode.RUN, t.toString(), null);
    }

    /// Reads an element's children by name; properties go under their own names with the
    /// `val` attribute as a text run.
    private static Map<String, MathNode> slots(XmlScanner x, List<MathNode> cells) throws IOException {
        Map<String, MathNode> m = new HashMap<String, MathNode>();
        for (int ev = x.next(); ev != XmlScanner.END; ev = x.next()) {
            if (ev == XmlScanner.EOF) {
                throw new IOException("Truncated equation");
            }
            if (ev != XmlScanner.START) {
                continue;
            }
            String name = x.name;
            if (name.endsWith("Pr")) {
                props(x, m);
            } else if ("mr".equals(name)) {
                List<MathNode> row = new ArrayList<MathNode>();
                Map<String, MathNode> inner = slots(x, row);
                if (row.isEmpty() && inner.get("e") != null) {
                    row.add(inner.get("e"));
                }
                cells.add(MathNode.row(row.toArray(new MathNode[row.size()])));
            } else {
                MathNode n = children(x);
                if ("e".equals(name)) {
                    cells.add(n);
                }
                if (!m.containsKey(name)) {
                    m.put(name, n);
                }
            }
        }
        return m;
    }

    private static void props(XmlScanner x, Map<String, MathNode> m) throws IOException {
        int depth = 1;
        while (depth > 0) {
            int ev = x.next();
            if (ev == XmlScanner.EOF) {
                throw new IOException("Truncated equation");
            }
            if (ev == XmlScanner.END) {
                depth--;
            } else if (ev == XmlScanner.START) {
                String v = x.attr("val");
                m.put("@" + x.name, MathNode.run(v == null ? "1" : v));
                depth++;
            }
        }
    }

    private static String prop(Map<String, MathNode> m, String name, String fallback) {
        MathNode n = m.get("@" + name);
        return n == null ? fallback : n.text;
    }

    private static MathNode slot(Map<String, MathNode> m, String name) {
        MathNode n = m.get(name);
        return n == null ? MathNode.row(null) : n;
    }

    private static boolean on(Map<String, MathNode> m, String name) {
        String v = prop(m, name, "0");
        return "1".equals(v) || "on".equals(v) || "true".equals(v);
    }

    private static MathNode element(XmlScanner x) throws IOException {
        String name = x.name;
        if ("r".equals(name)) {
            return run(x);
        }
        if (name.endsWith("Pr")) {
            x.skipElement();
            return null;
        }
        boolean structure = "f".equals(name) || "rad".equals(name) || "sSup".equals(name)
                || "sSub".equals(name) || "sSubSup".equals(name) || "nary".equals(name)
                || "d".equals(name) || "m".equals(name) || "acc".equals(name);
        if (!structure) {
            return children(x);
        }
        List<MathNode> cells = new ArrayList<MathNode>();
        Map<String, MathNode> m = slots(x, cells);
        if ("f".equals(name)) {
            return new MathNode(MathNode.FRAC, null, new MathNode[] {slot(m, "num"), slot(m, "den")});
        }
        if ("rad".equals(name)) {
            MathNode deg = on(m, "degHide") ? MathNode.row(null) : slot(m, "deg");
            return new MathNode(MathNode.ROOT, null, new MathNode[] {slot(m, "e"), deg});
        }
        if ("sSup".equals(name)) {
            return new MathNode(MathNode.SUP, null, new MathNode[] {slot(m, "e"), slot(m, "sup")});
        }
        if ("sSub".equals(name)) {
            return new MathNode(MathNode.SUB, null, new MathNode[] {slot(m, "e"), slot(m, "sub")});
        }
        if ("sSubSup".equals(name)) {
            return new MathNode(MathNode.SUBSUP, null, new MathNode[] {slot(m, "e"), slot(m, "sub"),
                slot(m, "sup")});
        }
        if ("nary".equals(name)) {
            String chr = prop(m, "chr", String.valueOf((char) 0x222b));
            MathNode sub = on(m, "subHide") ? MathNode.row(null) : slot(m, "sub");
            MathNode sup = on(m, "supHide") ? MathNode.row(null) : slot(m, "sup");
            return new MathNode(MathNode.NARY, chr.length() == 0 ? String.valueOf((char) 0x222b) : chr,
                    new MathNode[] {sub, sup, slot(m, "e")});
        }
        if ("d".equals(name)) {
            String beg = prop(m, "begChr", "(");
            String end = prop(m, "endChr", ")");
            List<MathNode> parts = new ArrayList<MathNode>();
            for (int i = 0; i < cells.size(); i++) {
                if (i > 0) {
                    parts.add(MathNode.run(prop(m, "sepChr", "|")));
                }
                parts.add(cells.get(i));
            }
            String pair = (beg.length() == 0 ? " " : beg.substring(0, 1)) + (end.length() == 0 ? " " : end.substring(0, 1));
            return new MathNode(MathNode.DELIM, pair, new MathNode[] {collapse(parts)});
        }
        if ("m".equals(name)) {
            int cols = 1;
            for (MathNode r : cells) {
                cols = Math.max(cols, r.childCount());
            }
            List<MathNode> flat = new ArrayList<MathNode>();
            for (MathNode r : cells) {
                for (int j = 0; j < cols; j++) {
                    flat.add(j < r.childCount() ? r.child(j) : MathNode.row(null));
                }
            }
            return new MathNode(MathNode.MATRIX, String.valueOf(cols), flat.toArray(new MathNode[flat.size()]));
        }
        return new MathNode(MathNode.ACCENT, prop(m, "chr", String.valueOf((char) 0x302)),
                new MathNode[] {slot(m, "e")});
    }

    // ------------------------------------------------------------------ MathML out

    static void mathml(StringBuilder b, MathNode n) {
        switch (n.kind) {
            case MathNode.ROW:
                b.append("<math:mrow>");
                for (int i = 0; i < n.childCount(); i++) {
                    mathml(b, n.child(i));
                }
                b.append("</math:mrow>");
                break;
            case MathNode.RUN: {
                char c = n.text.length() > 0 ? n.text.charAt(0) : ' ';
                String tag = c >= '0' && c <= '9' ? "mn" : MathLinear.isWordChar(c) ? "mi" : "mo";
                leaf(b, tag, n.text);
                break;
            }
            case MathNode.TEXT:
                leaf(b, "mtext", n.text);
                break;
            case MathNode.FRAC:
                pair(b, "mfrac", n.child(0), n.child(1));
                break;
            case MathNode.ROOT:
                if (n.child(1).isEmpty()) {
                    b.append("<math:msqrt>");
                    mathml(b, n.child(0));
                    b.append("</math:msqrt>");
                } else {
                    pair(b, "mroot", n.child(0), n.child(1));
                }
                break;
            case MathNode.SUP:
                pair(b, "msup", n.child(0), n.child(1));
                break;
            case MathNode.SUB:
                pair(b, "msub", n.child(0), n.child(1));
                break;
            case MathNode.SUBSUP:
                b.append("<math:msubsup>");
                mathml(b, n.child(0));
                mathml(b, n.child(1));
                mathml(b, n.child(2));
                b.append("</math:msubsup>");
                break;
            case MathNode.NARY:
                b.append("<math:mrow><math:munderover>");
                leaf(b, "mo", n.text);
                mathml(b, n.child(0));
                mathml(b, n.child(1));
                b.append("</math:munderover>");
                mathml(b, n.child(2));
                b.append("</math:mrow>");
                break;
            case MathNode.DELIM:
                b.append("<math:mrow>");
                leaf(b, "mo", n.text.length() > 0 ? n.text.substring(0, 1) : "(");
                mathml(b, n.child(0));
                leaf(b, "mo", n.text.length() > 1 ? n.text.substring(1, 2) : ")");
                b.append("</math:mrow>");
                break;
            case MathNode.MATRIX: {
                int cols = MathLinear.columns(n);
                b.append("<math:mtable>");
                for (int i = 0; i < n.childCount(); i++) {
                    if (i % cols == 0) {
                        b.append(i == 0 ? "<math:mtr>" : "</math:mtr><math:mtr>");
                    }
                    b.append("<math:mtd>");
                    mathml(b, n.child(i));
                    b.append("</math:mtd>");
                }
                b.append("</math:mtr></math:mtable>");
                break;
            }
            default:
                b.append("<math:mover accent=\"true\">");
                mathml(b, n.child(0));
                leaf(b, "mo", n.text);
                b.append("</math:mover>");
                break;
        }
    }

    private static void leaf(StringBuilder b, String tag, String text) {
        b.append("<math:").append(tag).append('>');
        XmlText.escape(b, text);
        b.append("</math:").append(tag).append('>');
    }

    private static void pair(StringBuilder b, String tag, MathNode a, MathNode c) {
        b.append("<math:").append(tag).append('>');
        mathml(b, a);
        mathml(b, c);
        b.append("</math:").append(tag).append('>');
    }
}
