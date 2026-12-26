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
package com.codename1.wordprocessing;

import com.codename1.impl.office.Rgb;
import com.codename1.impl.office.XmlText;
import com.codename1.impl.xml.XmlScanner;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// A DOCX SmartArt diagram's own parts: reading the data model (`dgm:dataModel`, points and
/// connections) into a `DrawingGraphic` outline, falling back to the shapes of the drawing part
/// (`dsp:drawing`), and writing a diagram back as the five parts Word reads -- data model,
/// layout, quick style, colours and a regenerated drawing. An instance holds the parts as they
/// were read, so a diagram nobody edited is written back byte for byte.
final class SmartArtParts {
    static final String DGM = "http://schemas.openxmlformats.org/drawingml/2006/diagram";
    static final String DSP = "http://schemas.microsoft.com/office/drawing/2008/diagram";
    static final String A = "http://schemas.openxmlformats.org/drawingml/2006/main";
    static final String DRAWING_REL = "http://schemas.microsoft.com/office/2007/relationships/diagramDrawing";
    private static final String URN = "urn:microsoft.com/office/officeart/2005/8/";
    private static final String[] LAYOUTS = {"list", "process", "cycle", "hierarchy", "pyramid"};
    private static final String[] LAYOUT_IDS = {"layout/default", "layout/process1", "layout/cycle2",
        "layout/hierarchy1", "layout/pyramid1"};
    private static final String[] LAYOUT_ALGS = {"snake", "lin", "cycle", "hierRoot", "pyra"};
    private static final String[] COLOR_IDS = {"accent1_2", "colorful1", "accent6_2", "accent2_2",
        "accent3_2"};
    private static final int MAX_DEPTH = 32;

    /// The parts as read: data model, layout, quick style, colours and drawing (null when absent).
    final byte[][] original;

    /// The diagram the parts were read as; an edit makes a different graphic, which is written
    /// from scratch instead.
    final DrawingGraphic graphic;

    private SmartArtParts(byte[][] original, DrawingGraphic graphic) {
        this.original = original;
        this.graphic = graphic;
    }

    /// Whether the original parts still describe `g`.
    boolean describes(DrawingGraphic g) {
        return graphic.equals(g) && original[0] != null && original[1] != null
                && original[2] != null && original[3] != null;
    }

    // ------------------------------------------------------------------ reading

    /// Reads a diagram from its parts, in the order of `original`; null when neither the data
    /// model nor the drawing yields a single node.
    static SmartArtParts read(byte[][] parts, long[] budget) throws IOException {
        String outline = "";
        String loType = null;
        String csType = null;
        if (parts[0] != null) {
            String[] r = dataModel(new XmlScanner(new ByteArrayInputStream(parts[0]), budget));
            outline = r[0];
            loType = r[1];
            csType = r[2];
        }
        if (outline.length() == 0 && parts[4] != null) {
            outline = drawingText(new XmlScanner(new ByteArrayInputStream(parts[4]), budget));
        }
        if (outline.length() == 0) {
            return null;
        }
        if (loType == null && parts[1] != null) {
            loType = uniqueId(new XmlScanner(new ByteArrayInputStream(parts[1]), budget));
        }
        if (csType == null && parts[3] != null) {
            csType = uniqueId(new XmlScanner(new ByteArrayInputStream(parts[3]), budget));
        }
        DrawingGraphic g = DrawingGraphic.smartArt(layoutFamily(loType), colorSet(csType), outline);
        return new SmartArtParts(parts, g);
    }

    /// The layout family a layout id belongs to, by the words Office's ids are built from.
    static String layoutFamily(String id) {
        if (id == null) {
            return "list";
        }
        if (has(id, "hierarchy") || has(id, "orgChart")) {
            return "hierarchy";
        }
        if (has(id, "cycle") || has(id, "radial")) {
            return "cycle";
        }
        if (has(id, "pyramid")) {
            return "pyramid";
        }
        if (has(id, "process") || has(id, "chevron") || has(id, "arrow")) {
            return "process";
        }
        return "list";
    }

    // whether `id` contains `word`, ignoring ASCII case (Office spells hProcess9, OrgChart1)
    private static boolean has(String id, String word) {
        for (int i = 0; i + word.length() <= id.length(); i++) {
            if (id.regionMatches(true, i, word, 0, word.length())) {
                return true;
            }
        }
        return false;
    }

    /// The colour set a colours id stands for; 0 when unknown.
    static int colorSet(String id) {
        if (id == null) {
            return 0;
        }
        for (int i = 0; i < COLOR_IDS.length; i++) {
            if (id.endsWith("/" + COLOR_IDS[i])) {
                return i;
            }
        }
        return has(id, "colorful") ? 1 : 0;
    }

    private static String uniqueId(XmlScanner x) throws IOException {
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START) {
                return x.attr("uniqueId");
            }
        }
        return null;
    }

    // the outline, layout id and colours id of a dgm:dataModel
    private static String[] dataModel(XmlScanner x) throws IOException {
        Map<String, String> text = new HashMap<String, String>();
        Map<String, String> types = new HashMap<String, String>();
        Map<String, List<String[]>> children = new HashMap<String, List<String[]>>();
        String doc = null;
        String loType = null;
        String csType = null;
        String pt = null;
        boolean inText = false;
        StringBuilder t = new StringBuilder();
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START) {
                String n = x.name;
                if ("pt".equals(n)) {
                    pt = x.attr("modelId");
                    String type = x.attr("type");
                    types.put(pt, type == null ? "node" : type);
                    if ("doc".equals(type)) {
                        doc = pt;
                    }
                    t.setLength(0);
                } else if ("prSet".equals(n) && pt != null && pt.equals(doc)) {
                    loType = x.attr("loTypeId");
                    csType = x.attr("csTypeId");
                } else if ("t".equals(n) && pt != null) {
                    if (inText) {
                        t.append(x.elementText());
                    } else {
                        inText = true;
                    }
                } else if ("p".equals(n) && inText && t.length() > 0) {
                    t.append(' ');
                } else if ("cxn".equals(n)) {
                    String type = x.attr("type");
                    String src = x.attr("srcId");
                    String dest = x.attr("destId");
                    if ((type == null || "parOf".equals(type)) && src != null && dest != null) {
                        List<String[]> l = children.get(src);
                        if (l == null) {
                            l = new ArrayList<String[]>();
                            children.put(src, l);
                        }
                        String ord = x.attr("srcOrd");
                        l.add(new String[] {ord == null ? "0" : ord, dest});
                    }
                }
            } else if (e == XmlScanner.END) {
                if ("t".equals(x.name)) {
                    inText = false;
                } else if ("pt".equals(x.name) && pt != null) {
                    text.put(pt, clean(t.toString()));
                    pt = null;
                }
            }
        }
        StringBuilder out = new StringBuilder();
        if (doc != null) {
            walk(doc, 0, text, types, children, new HashSet<String>(), out);
        }
        return new String[] {out.toString(), loType, csType};
    }

    private static void walk(String id, int level, Map<String, String> text, Map<String, String> types,
            Map<String, List<String[]>> children, Set<String> seen, StringBuilder out) {
        List<String[]> l = children.get(id);
        if (l == null || level > MAX_DEPTH || !seen.add(id)) {
            return;
        }
        String[][] sorted = l.toArray(new String[l.size()][]);
        for (int i = 1; i < sorted.length; i++) {
            for (int j = i; j > 0 && ord(sorted[j - 1][0]) > ord(sorted[j][0]); j--) {
                String[] s = sorted[j];
                sorted[j] = sorted[j - 1];
                sorted[j - 1] = s;
            }
        }
        for (String[] c : sorted) {
            if (!"node".equals(types.get(c[1]))) {
                continue;
            }
            if (out.length() > 0) {
                out.append('\n');
            }
            for (int i = 0; i < level; i++) {
                out.append('\t');
            }
            String s = text.get(c[1]);
            out.append(s == null ? "" : s);
            walk(c[1], level + 1, text, types, children, seen, out);
        }
    }

    private static int ord(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    // the text of every dsp:sp of a drawing part, one flat item each
    private static String drawingText(XmlScanner x) throws IOException {
        StringBuilder out = new StringBuilder();
        StringBuilder t = new StringBuilder();
        boolean inBody = false;
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START) {
                if ("txBody".equals(x.name)) {
                    inBody = true;
                    t.setLength(0);
                } else if (inBody && "t".equals(x.name)) {
                    t.append(x.elementText());
                } else if (inBody && "p".equals(x.name) && t.length() > 0) {
                    t.append(' ');
                }
            } else if (e == XmlScanner.END && "txBody".equals(x.name)) {
                inBody = false;
                String s = clean(t.toString());
                if (s.length() > 0) {
                    if (out.length() > 0) {
                        out.append('\n');
                    }
                    out.append(s);
                }
            }
        }
        return out.toString();
    }

    private static String clean(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c == '\t' || c == '\n' || c == '\r' ? ' ' : c);
        }
        return b.toString().trim();
    }

    // ------------------------------------------------------------------ writing

    private static String layoutIndex(DrawingGraphic g) {
        for (int i = 0; i < LAYOUTS.length; i++) {
            if (LAYOUTS[i].equals(g.style)) {
                return Integer.toString(i);
            }
        }
        return "0";
    }

    private static String guid(int n) {
        String h = Integer.toHexString(n);
        StringBuilder b = new StringBuilder("{00000000-0000-0000-0000-");
        for (int i = h.length(); i < 12; i++) {
            b.append('0');
        }
        return b.append(h).append('}').toString();
    }

    private static int level(String line) {
        int n = 0;
        while (n < line.length() && line.charAt(n) == '\t') {
            n++;
        }
        return n;
    }

    /// The data model of `g`, its drawing part named by `drawingRel`.
    static String dataXml(DrawingGraphic g, String drawingRel) {
        int li = Integer.parseInt(layoutIndex(g));
        StringBuilder pts = new StringBuilder();
        StringBuilder cxns = new StringBuilder();
        pts.append("<dgm:pt modelId=\"").append(guid(1)).append("\" type=\"doc\"><dgm:prSet loTypeId=\"")
                .append(URN).append(LAYOUT_IDS[li]).append("\" loCatId=\"").append(LAYOUTS[li])
                .append("\" qsTypeId=\"").append(URN).append("quickstyle/simple1\" qsCatId=\"simple\" ")
                .append("csTypeId=\"").append(URN).append("colors/").append(COLOR_IDS[g.color])
                .append("\" csCatId=\"accent1\"/><dgm:spPr/><dgm:t><a:bodyPr/><a:lstStyle/><a:p>")
                .append("<a:endParaRPr lang=\"en-US\"/></a:p></dgm:t></dgm:pt>");
        List<String> lines = g.lines();
        // the parent at each level and how many children each node has had so far
        int[] parents = new int[MAX_DEPTH + 2];
        Map<Integer, Integer> counts = new HashMap<Integer, Integer>();
        parents[0] = 1;
        int next = 2;
        for (String line : lines) {
            int lv = Math.min(MAX_DEPTH, level(line));
            int node = next++;
            int par = next++;
            int sib = next++;
            int cxn = next++;
            int parent = parents[lv];
            Integer c = counts.get(Integer.valueOf(parent));
            int ord = c == null ? 0 : c.intValue();
            counts.put(Integer.valueOf(parent), Integer.valueOf(ord + 1));
            parents[lv + 1] = node;
            pts.append("<dgm:pt modelId=\"").append(guid(node)).append("\"><dgm:prSet phldrT=\"[Text]\"/>")
                    .append("<dgm:spPr/><dgm:t><a:bodyPr/><a:lstStyle/><a:p><a:r><a:rPr lang=\"en-US\"/><a:t>");
            XmlText.escape(pts, line.substring(level(line)));
            pts.append("</a:t></a:r></a:p></dgm:t></dgm:pt>");
            trans(pts, par, "parTrans", cxn);
            trans(pts, sib, "sibTrans", cxn);
            cxns.append("<dgm:cxn modelId=\"").append(guid(cxn)).append("\" srcId=\"").append(guid(parent))
                    .append("\" destId=\"").append(guid(node)).append("\" srcOrd=\"").append(ord)
                    .append("\" destOrd=\"0\" parTransId=\"").append(guid(par)).append("\" sibTransId=\"")
                    .append(guid(sib)).append("\"/>");
        }
        return DocxWriter.XML + "<dgm:dataModel xmlns:dgm=\"" + DGM + "\" xmlns:a=\"" + A
                + "\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                + "<dgm:ptLst>" + pts + "</dgm:ptLst><dgm:cxnLst>" + cxns + "</dgm:cxnLst><dgm:bg/>"
                + "<dgm:whole/><dgm:extLst><a:ext uri=\"http://schemas.microsoft.com/office/drawing/2008/"
                + "diagram\"><dsp:dataModelExt xmlns:dsp=\"" + DSP + "\" relId=\"" + drawingRel
                + "\" minVer=\"" + DGM + "\"/></a:ext></dgm:extLst></dgm:dataModel>";
    }

    private static void trans(StringBuilder b, int id, String type, int cxn) {
        b.append("<dgm:pt modelId=\"").append(guid(id)).append("\" type=\"").append(type)
                .append("\" cxnId=\"").append(guid(cxn)).append("\"><dgm:prSet/><dgm:spPr/><dgm:t>")
                .append("<a:bodyPr/><a:lstStyle/><a:p><a:endParaRPr lang=\"en-US\"/></a:p></dgm:t></dgm:pt>");
    }

    /// A layout definition naming the Office layout of the family, with a minimal node tree.
    static String layoutXml(DrawingGraphic g) {
        int li = Integer.parseInt(layoutIndex(g));
        return DocxWriter.XML + "<dgm:layoutDef xmlns:dgm=\"" + DGM + "\" xmlns:a=\"" + A
                + "\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" "
                + "uniqueId=\"" + URN + LAYOUT_IDS[li] + "\"><dgm:title val=\"\"/><dgm:desc val=\"\"/>"
                + "<dgm:catLst><dgm:cat type=\"" + LAYOUTS[li] + "\" pri=\"400\"/></dgm:catLst>"
                + "<dgm:layoutNode name=\"diagram\"><dgm:alg type=\"" + LAYOUT_ALGS[li] + "\"/>"
                + "<dgm:shape r:blip=\"\"><dgm:adjLst/></dgm:shape><dgm:presOf/>"
                + "<dgm:forEach name=\"Name0\" axis=\"ch\" ptType=\"node\"><dgm:layoutNode name=\"node\">"
                + "<dgm:alg type=\"tx\"/><dgm:shape type=\"rect\" r:blip=\"\"><dgm:adjLst/></dgm:shape>"
                + "<dgm:presOf axis=\"desOrSelf\" ptType=\"node\"/></dgm:layoutNode></dgm:forEach>"
                + "</dgm:layoutNode></dgm:layoutDef>";
    }

    /// The simple quick style.
    static String styleXml() {
        String scene = "<dgm:scene3d><a:camera prst=\"orthographicFront\"/><a:lightRig rig=\"threePt\" "
                + "dir=\"t\"/></dgm:scene3d>";
        String zero = "<a:scrgbClr r=\"0\" g=\"0\" b=\"0\"/>";
        return DocxWriter.XML + "<dgm:styleDef xmlns:dgm=\"" + DGM + "\" xmlns:a=\"" + A + "\" uniqueId=\""
                + URN + "quickstyle/simple1\"><dgm:title val=\"\"/><dgm:desc val=\"\"/><dgm:catLst>"
                + "<dgm:cat type=\"simple\" pri=\"10100\"/></dgm:catLst>" + scene
                + "<dgm:styleLbl name=\"node1\">" + scene + "<dgm:sp3d/><dgm:txPr/><dgm:style><a:lnRef "
                + "idx=\"2\">" + zero + "</a:lnRef><a:fillRef idx=\"1\">" + zero + "</a:fillRef><a:effectRef "
                + "idx=\"0\">" + zero + "</a:effectRef><a:fontRef idx=\"minor\"><a:schemeClr val=\"lt1\"/>"
                + "</a:fontRef></dgm:style></dgm:styleLbl></dgm:styleDef>";
    }

    /// The colours definition of the diagram's colour set.
    static String colorsXml(DrawingGraphic g) {
        String id = COLOR_IDS[g.color];
        String accent = g.color == 1 ? "accent2" : "accent" + id.charAt(6);
        return DocxWriter.XML + "<dgm:colorsDef xmlns:dgm=\"" + DGM + "\" xmlns:a=\"" + A + "\" uniqueId=\""
                + URN + "colors/" + id + "\"><dgm:title val=\"\"/><dgm:desc val=\"\"/><dgm:catLst><dgm:cat "
                + "type=\"" + (g.color == 1 ? "colorful" : accent) + "\" pri=\"11200\"/></dgm:catLst>"
                + "<dgm:styleLbl name=\"node1\"><dgm:fillClrLst meth=\"repeat\"><a:schemeClr val=\"" + accent
                + "\"/></dgm:fillClrLst><dgm:linClrLst meth=\"repeat\"><a:schemeClr val=\"lt1\"/>"
                + "</dgm:linClrLst><dgm:effectClrLst/><dgm:txLinClrLst/><dgm:txFillClrLst meth=\"repeat\">"
                + "<a:schemeClr val=\"lt1\"/></dgm:txFillClrLst><dgm:txEffectClrLst/></dgm:styleLbl>"
                + "</dgm:colorsDef>";
    }

    /// The drawing part Word shows until it lays the diagram out itself: our own layout's marks.
    static String drawingXml(DrawingGraphic g, float w, float h) {
        StringBuilder b = new StringBuilder(DocxWriter.XML);
        b.append("<dsp:drawing xmlns:dgm=\"").append(DGM).append("\" xmlns:dsp=\"").append(DSP)
                .append("\" xmlns:a=\"").append(A).append("\"><dsp:spTree><dsp:nvGrpSpPr><dsp:cNvPr ")
                .append("id=\"0\" name=\"\"/><dsp:cNvGrpSpPr/></dsp:nvGrpSpPr><dsp:grpSpPr/>");
        int k = 1;
        for (DrawingGraphic.Mark m : g.marks(w, h, 1)) {
            b.append("<dsp:sp modelId=\"").append(guid(0x100000 + k)).append("\"><dsp:nvSpPr><dsp:cNvPr id=\"")
                    .append(k).append("\" name=\"\"/><dsp:cNvSpPr/></dsp:nvSpPr><dsp:spPr>");
            k++;
            if (m.text != null) {
                b.append("<a:xfrm><a:off x=\"").append(Math.round(m.tx * 12700)).append("\" y=\"")
                        .append(Math.round(m.ty * 12700)).append("\"/><a:ext cx=\"")
                        .append(Math.max(1, Math.round(m.tw * 12700))).append("\" cy=\"")
                        .append(Math.max(1, Math.round(m.th * 12700))).append("\"/></a:xfrm><a:prstGeom ")
                        .append("prst=\"rect\"><a:avLst/></a:prstGeom><a:noFill/><a:ln><a:noFill/></a:ln>")
                        .append("</dsp:spPr><dsp:txBody><a:bodyPr lIns=\"0\" tIns=\"0\" rIns=\"0\" bIns=\"0\" ")
                        .append("anchor=\"ctr\"/><a:lstStyle/>");
                int start = 0;
                while (true) {
                    int nl = m.text.indexOf('\n', start);
                    b.append("<a:p><a:pPr algn=\"ctr\"/><a:r><a:rPr lang=\"en-US\" sz=\"")
                            .append(Math.max(100, Math.round(m.textSize * 100))).append("\"><a:solidFill>")
                            .append("<a:srgbClr val=\"").append(Rgb.hex(m.textColor))
                            .append("\"/></a:solidFill></a:rPr><a:t>");
                    XmlText.escape(b, nl < 0 ? m.text.substring(start) : m.text.substring(start, nl));
                    b.append("</a:t></a:r></a:p>");
                    if (nl < 0) {
                        break;
                    }
                    start = nl + 1;
                }
                b.append("</dsp:txBody></dsp:sp>");
            } else {
                DocxWriter.markGeometry(b, m);
                b.append("</dsp:spPr></dsp:sp>");
            }
        }
        return b.append("</dsp:spTree></dsp:drawing>").toString();
    }
}
