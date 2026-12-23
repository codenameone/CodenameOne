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

package com.codename1.designimport;

import com.codename1.art.AdjustmentNode;
import com.codename1.art.ArtNode;
import com.codename1.art.ArtPaint;
import com.codename1.art.BlendMode;
import com.codename1.art.GradientPaint;
import com.codename1.art.GroupNode;
import com.codename1.art.ImagePaint;
import com.codename1.art.Matrix;
import com.codename1.art.RasterNode;
import com.codename1.art.ShapeNode;
import com.codename1.art.SolidPaint;
import com.codename1.art.StrokeStyle;
import com.codename1.art.TextNode;
import com.codename1.art.TextRun;
import com.codename1.art.effects.Effect;
import com.codename1.ui.geom.GeneralPath;
import java.util.List;

/// Turns the scoped layers into a [DNode] tree in the scope's coordinates, reading each
/// layer's style into the node and noting what the generated form cannot reproduce.
final class TreeBuilder {
    /// Counts nodes in the order the design paints them.
    private int painted;

    static final String STAGE = "detect";
    private final ImportSession session;
    private double originX;
    private double originY;
    private int counter;

    TreeBuilder(ImportSession session) {
        this.session = session;
    }

    double originX() {
        return originX;
    }

    double originY() {
        return originY;
    }

    DNode build(ArtNode scope, Matrix scopeToDoc) {
        double[] box = scope instanceof GroupNode ? ScopeStage.localBox((GroupNode) scope) : scope.getLocalBounds();
        if (scope instanceof GroupNode && ((GroupNode) scope).getFrame() == null && coversDocument(scope)
                && Math.abs(scopeToDoc.getA()) > 0 && Math.abs(scopeToDoc.getD()) > 0) {
            // A format without frames (SVG): the screen is the document's page, not the union
            // of what is drawn, which a centred title or an overflowing row makes wider.
            {
                double a = scopeToDoc.getA();
                double d = scopeToDoc.getD();
                box = new double[]{-scopeToDoc.getE() / a, -scopeToDoc.getF() / d,
                    session.getDocument().getWidth() / Math.abs(a), session.getDocument().getHeight() / Math.abs(d)};
            }
        }
        if (box == null) {
            box = new double[]{0, 0, session.getDocument().getWidth(), session.getDocument().getHeight()};
        }
        originX = scopeToDoc.mapX(box[0], box[1]);
        originY = scopeToDoc.mapY(box[0], box[1]);
        DNode root = node(scope, scopeToDoc, 0);
        if (root == null) {
            root = new DNode("root", "Screen", 0, 0, box[2], box[3]);
        }
        root.x = 0;
        root.y = 0;
        root.w = box[2] * Math.abs(scopeToDoc.getA());
        root.h = box[3] * Math.abs(scopeToDoc.getD());
        root.parentToDoc = null;
        root.role = DNode.Role.SCREEN;
        root.confidence = 1;
        root.reason = "the imported scope";
        return root;
    }

    /// Whether `n` is the document root or reaches it through groups that hold nothing else.
    private boolean coversDocument(ArtNode n) {
        com.codename1.art.ArtDocument doc = session.getDocument();
        ArtNode cur = n;
        while (cur != null && cur != doc.getRoot()) { // NOPMD CompareObjectsWithEquals - identity
            GroupNode p = doc.parentOf(cur);
            if (p == null || p.getChildren().size() != 1 || p.getFrame() != null) {
                return false;
            }
            cur = p;
        }
        return cur != null;
    }

    private String id(ArtNode n) {
        String id = n.getId();
        return id == null || id.length() == 0 ? "n" + (counter++) : id;
    }

    private DNode node(ArtNode n, Matrix toDoc, int depth) {
        if (!n.isVisible() || depth > 64) {
            return null;
        }
        Matrix m = depth == 0 ? toDoc : toDoc.multiply(n.getTransform());
        if (depth > 0 && !n.getTransform().isIdentity() && (Math.abs(n.getTransform().getB()) > 0.001
                || Math.abs(n.getTransform().getC()) > 0.001)) {
            // Rotated or skewed: a component cannot be, so the layer becomes a picture.
            DNode d = leafBox(n, toDoc);
            if (d != null) {
                d.rasterize = true;
                d.role = DNode.Role.IMAGE;
                d.parentToDoc = toDoc;
                session.issue(STAGE, Issue.Severity.WARNING, d, "rotated",
                        "\"" + label(n) + "\" is rotated or skewed; it is exported as an image.",
                        "Accept, or straighten it in the design.");
            }
            return d;
        }
        if (n instanceof AdjustmentNode) {
            session.issue(STAGE, Issue.Severity.WARNING, null, "adjustment-layer:" + id(n),
                    "Adjustment layer \"" + label(n) + "\" has no form equivalent and was dropped.",
                    "Bake it into the images it adjusts.");
            return null;
        }
        DNode d;
        if (n instanceof GroupNode) {
            d = group((GroupNode) n, m, depth);
        } else if (n instanceof TextNode) {
            d = text((TextNode) n, m);
        } else if (n instanceof ShapeNode) {
            d = shape((ShapeNode) n, m);
        } else if (n instanceof RasterNode) {
            d = leafBox(n, depth == 0 ? m : toDoc);
            if (d != null) {
                d.rasterize = true;
                d.role = DNode.Role.IMAGE;
            }
        } else {
            return null;
        }
        if (d == null) {
            return null;
        }
        d.source = n;
        d.parentToDoc = toDoc;
        d.freeBefore = "true".equals(n.getAttribute("freeBefore"));
        d.freeAfter = "true".equals(n.getAttribute("freeAfter"));
        commonStyle(n, d);
        return d;
    }

    private DNode leafBox(ArtNode n, Matrix parentToDoc) {
        double[] b = n.getBounds();
        if (b == null) {
            return null;
        }
        return box(n, parentToDoc, b);
    }

    /// A layer's name, or its kind when it has none: messages quote it, and "null" helps nobody.
    static String label(ArtNode n) {
        String name = n.getName();
        if (name != null && name.length() > 0) {
            return name;
        }
        if (n instanceof TextNode) {
            return "Text";
        }
        if (n instanceof GroupNode) {
            return "Group";
        }
        if (n instanceof RasterNode) {
            return "Image";
        }
        return "Shape";
    }

    private DNode box(ArtNode n, Matrix m, double[] b) {
        double x = m.mapX(b[0], b[1]) - originX;
        double y = m.mapY(b[0], b[1]) - originY;
        double w = b[2] * Math.abs(m.getA());
        double h = b[3] * Math.abs(m.getD());
        if (w <= 0.01 && h <= 0.01) {
            return null;
        }
        DNode d = new DNode(id(n), label(n), x, y, w, h);
        d.z = ++painted;
        d.source = n;
        return d;
    }

    private DNode group(GroupNode g, Matrix m, int depth) {
        double[] b = ScopeStage.localBox(g);
        if (b == null) {
            return null;
        }
        DNode d = box(g, m, b);
        if (d == null) {
            return null;
        }
        ArtPaint bg = g.getBackground();
        if (bg != null) {
            paint(bg, d, g);
        }
        String r = g.getAttribute("cornerRadius");
        if (r != null) {
            d.radius = ImportSession.dbl(r, 0);
        }
        List<ArtNode> ch = g.getChildren();
        for (int i = 0; i < ch.size(); i++) {
            DNode c = node(ch.get(i), m, depth + 1);
            if (c != null) {
                d.children.add(c);
            }
        }
        double[] rect = g.getMask() != null && isRectangle(g.getMask()) ? maskBox(g.getMask(), m) : null;
        if (rect != null && rect.length == 4 && layersFit(d, rect)) {
            // A plain rectangle mask (an artboard's background marked as its mask is the common
            // case) only cuts to a box, which a container does too: keep the layers. Layers
            // wholly outside it never show, and go.
            for (int i = d.children.size() - 1; i >= 0; i--) {
                DNode c = d.children.get(i);
                if (c.right() <= rect[0] || c.x >= rect[0] + rect[2] || c.bottom() <= rect[1] || c.y >= rect[1] + rect[3]) {
                    d.children.remove(i);
                }
            }
            clip(d, rect[0], rect[1], rect[2], rect[3]);
        } else if (g.getMask() != null) {
            // What shows is the masked content, which only the renderer can produce: the group
            // ships as one picture, cut to the mask's box.
            double[] mb = g.getMask().getBounds();
            if (mb != null) {
                clip(d, m.mapX(mb[0], mb[1]) - originX, m.mapY(mb[0], mb[1]) - originY,
                        mb[2] * Math.abs(m.getA()), mb[3] * Math.abs(m.getD()));
            }
            d.children.clear();
            d.rasterize = true;
            d.role = DNode.Role.IMAGE;
            d.roleLocked = false;
            session.issue(STAGE, Issue.Severity.INFO, d, "mask",
                    "\"" + label(g) + "\" is masked; it is exported as one image.",
                    "Accept, or remove the mask in the design to import its layers.");
            return d;
        }
        mergeStrokeOverlays(d);
        collapseText(d);
        collapseWrappers(d);
        absorbBackground(d);
        if (g.getClipPath() != null && !g.isClipToFrame()) {
            session.issue(STAGE, Issue.Severity.WARNING, d, "clip-path",
                    "\"" + label(g) + "\" is clipped to a shape; a container clips only to its rectangle.",
                    "Rasterize it (set rasterize) if the clip shape matters.");
        }
        if (depth > 0 && g.getFrame() == null && d.background == null && d.borderColor == null && !d.children.isEmpty()) {
            // A plain group is as big as what it shows, not as what its children would show
            // unclipped: a masked picture inside reports the whole image.
            double x0 = Double.MAX_VALUE;
            double y0 = Double.MAX_VALUE;
            double x1 = -Double.MAX_VALUE;
            double y1 = -Double.MAX_VALUE;
            for (int i = 0; i < d.children.size(); i++) {
                DNode c = d.children.get(i);
                x0 = Math.min(x0, c.x);
                y0 = Math.min(y0, c.y);
                x1 = Math.max(x1, c.right());
                y1 = Math.max(y1, c.bottom());
            }
            d.x = x0;
            d.y = y0;
            d.w = x1 - x0;
            d.h = y1 - y0;
        }
        return d;
    }

    /// Some writers (SVG among them) split a filled, stroked rectangle into a fill and a
    /// stroke a little larger. Put back together, it is one box with a border.
    static void mergeStrokeOverlays(DNode d) {
        for (int i = 0; i < d.children.size(); i++) {
            DNode a = d.children.get(i);
            if (a.background == null || a.borderColor != null || !a.children.isEmpty() || a.rasterize) {
                continue;
            }
            for (int j = 0; j < d.children.size(); j++) {
                DNode b = d.children.get(j);
                if (j == i || b.background != null || b.borderColor == null || !b.children.isEmpty() || b.rasterize) {
                    continue;
                }
                double slack = Math.max(3, b.borderWidth * 2 + 1);
                if (Math.abs(a.x - b.x) <= slack && Math.abs(a.y - b.y) <= slack && Math.abs(a.right() - b.right()) <= slack
                        && Math.abs(a.bottom() - b.bottom()) <= slack) {
                    a.borderColor = b.borderColor;
                    a.borderWidth = b.borderWidth;
                    a.radius = Math.max(a.radius, b.radius);
                    d.children.remove(j);
                    if (j < i) {
                        i--;
                    }
                    break;
                }
            }
        }
    }

    /// An HTML paragraph or heading that paints nothing is its text: the text takes the
    /// element's place, as wide as the element.
    private void collapseText(DNode d) {
        for (int i = 0; i < d.children.size(); i++) {
            DNode c = d.children.get(i);
            if (c.children.size() != 1 || c.background != null || c.borderColor != null || c.shadow || c.rasterize
                    || c.source == null || c.source.getAttribute("html.text") == null) {
                continue;
            }
            DNode t = c.children.get(0);
            double right = c.right() - (t.x - c.x);
            if (t.textAlign < 0 && right > t.right()) {
                t.w = right - t.x;
            }
            t.source = c.source;
            t.freeBefore = c.freeBefore;
            ImportSession.Override o = session.overrides.get(c.id);
            if (o != null && !session.overrides.containsKey(t.id)) {
                // Saved while the element was a node of its own.
                session.overrides.put(t.id, o);
            }
            d.children.set(i, t);
        }
    }

    /// A group nobody named that only wraps one layer and draws nothing of its own adds
    /// nesting and no meaning; the layer takes its place. A group a designer named is kept:
    /// the name is intent (measured on the docs Sketch files, collapsing those lowered the
    /// layout score of every one).
    static void collapseWrappers(DNode d) {
        for (int i = 0; i < d.children.size(); i++) {
            DNode c = d.children.get(i);
            while (c.children.size() == 1 && Text.isGenericName(c.name) && c.background == null && c.borderColor == null && !c.imageBackground
                    && !c.rasterize && c.source instanceof GroupNode && ((GroupNode) c.source).getMask() == null
                    && c.source.getAttribute("layoutMode") == null) {
                c = c.children.get(0);
            }
            d.children.set(i, c);
        }
    }

    private static void clip(DNode d, double x, double y, double w, double h) {
        double x0 = Math.max(d.x, x);
        double y0 = Math.max(d.y, y);
        double x1 = Math.min(d.right(), x + w);
        double y1 = Math.min(d.bottom(), y + h);
        if (x1 > x0 && y1 > y0) {
            d.x = x0;
            d.y = y0;
            d.w = x1 - x0;
            d.h = y1 - y0;
        }
    }

    /// Whether every subpath of `p` is closed.
    /// Whether a mask is an axis-aligned rectangle with square corners: every point of its
    /// outline is a corner of its bounds and the outline has only straight segments.
    private double[] maskBox(ArtNode mask, Matrix m) {
        double[] mb = mask.getBounds();
        if (mb == null) {
            return new double[0];
        }
        return new double[]{m.mapX(mb[0], mb[1]) - originX, m.mapY(mb[0], mb[1]) - originY,
            mb[2] * Math.abs(m.getA()), mb[3] * Math.abs(m.getD())};
    }

    /// Whether the mask box leaves every layer whole: each is inside it or wholly outside it.
    /// A layer the box cuts through shows only in part, which only a picture reproduces.
    private static boolean layersFit(DNode d, double[] r) {
        for (int i = 0; i < d.children.size(); i++) {
            DNode c = d.children.get(i);
            boolean outside = c.right() <= r[0] || c.x >= r[0] + r[2] || c.bottom() <= r[1] || c.y >= r[1] + r[3];
            // Inside top to bottom is enough: a strip running past the side is a row that
            // scrolls sideways (LayoutStage.fitToScreen), which a container does by itself.
            boolean inside = c.y >= r[1] - 1 && c.bottom() <= r[1] + r[3] + 1;
            if (!outside && !inside) {
                return false;
            }
        }
        return true;
    }

    static boolean isRectangle(ArtNode mask) {
        if (!(mask instanceof ShapeNode) || mask.getTransform() != null && (Math.abs(mask.getTransform().getB()) > 1e-9 || Math.abs(mask.getTransform().getC()) > 1e-9)) {
            return false;
        }
        GeneralPath p = ((ShapeNode) mask).getPath();
        double[] b = ((ShapeNode) mask).getLocalBounds();
        if (p == null || b == null) {
            return false;
        }
        com.codename1.ui.geom.PathIterator it = p.getPathIterator();
        float[] c = new float[6];
        int points = 0;
        while (!it.isDone()) {
            int t = it.currentSegment(c);
            if (t == com.codename1.ui.geom.PathIterator.SEG_MOVETO || t == com.codename1.ui.geom.PathIterator.SEG_LINETO) {
                boolean xEdge = Math.abs(c[0] - b[0]) < 0.5 || Math.abs(c[0] - (b[0] + b[2])) < 0.5;
                boolean yEdge = Math.abs(c[1] - b[1]) < 0.5 || Math.abs(c[1] - (b[1] + b[3])) < 0.5;
                if (!xEdge || !yEdge) {
                    return false;
                }
                points++;
            } else if (t != com.codename1.ui.geom.PathIterator.SEG_CLOSE) {
                return false;
            }
            it.next();
        }
        return points >= 4;
    }

    static boolean isClosed(GeneralPath p) {
        if (p == null) {
            return true;
        }
        com.codename1.ui.geom.PathIterator it = p.getPathIterator();
        float[] c = new float[6];
        boolean open = false;
        boolean any = false;
        while (!it.isDone()) {
            int t = it.currentSegment(c);
            if (t == com.codename1.ui.geom.PathIterator.SEG_MOVETO) {
                if (open) {
                    return false;
                }
                open = false;
            } else if (t == com.codename1.ui.geom.PathIterator.SEG_CLOSE) {
                open = false;
            } else {
                open = true;
                any = true;
            }
            it.next();
        }
        return !open || !any;
    }

    /// A first child that is a plain shape filling its group is the group's background.
    static void absorbBackground(DNode d) {
        if (d.children.isEmpty()) {
            return;
        }
        DNode first = d.children.get(0);
        if (first.children.isEmpty() && first.text == null && !first.rasterize
                && first.w >= d.w * 0.97 && first.h >= d.h * 0.97
                && Math.abs(first.x - d.x) <= d.w * 0.03 + 1 && Math.abs(first.y - d.y) <= d.h * 0.03 + 1) {
            if (d.background == null) {
                d.background = first.background;
                d.backgroundAlpha = first.backgroundAlpha;
                d.gradientTo = first.gradientTo;
            }
            if (d.radius == 0) {
                d.radius = first.radius;
            }
            if (d.borderColor == null) {
                d.borderColor = first.borderColor;
                d.borderWidth = first.borderWidth;
            }
            d.shadow |= first.shadow;
            if (d.imageName == null && first.imageName != null) {
                d.imageName = first.imageName;
            }
            d.children.remove(0);
        }
    }

    private DNode text(TextNode t, Matrix m) {
        String set = t.getAttribute("html.box");
        double[] b = set == null ? t.getLocalBounds() : numbers(set);
        if (b == null || t.getText().trim().length() == 0) {
            return null;
        }
        DNode d = box(t, m, b);
        if (d == null) {
            return null;
        }
        d.text = t.getText();
        List<TextRun> runs = t.getRuns();
        if (!runs.isEmpty()) {
            TextRun r = runs.get(0);
            d.fontFamily = r.getFontFamily();
            d.fontSize = r.getSize() * Math.abs(m.getD());
            d.bold = r.isBold();
            d.italic = r.isItalic();
            d.underline = r.isUnderline();
            if (r.getFill() instanceof SolidPaint) {
                d.foreground = Integer.valueOf(((SolidPaint) r.getFill()).getColor());
            }
            boolean mixed = false;
            for (int i = 1; i < runs.size(); i++) {
                TextRun o = runs.get(i);
                if (o.getText().trim().length() == 0) {
                    continue;
                }
                if (o.getSize() != r.getSize() || o.isBold() != r.isBold() || o.isItalic() != r.isItalic()
                        || !same(o.getFill(), r.getFill())) {
                    mixed = true;
                }
            }
            if (mixed) {
                session.issue("style", Issue.Severity.TODO, d, "mixed-text",
                        "\"" + clip(d.text) + "\" mixes several text styles; the label uses the first one.",
                        "Split it into separate labels, or use a RichTextView.");
            }
        }
        d.textAlign = t.getAlign() == TextNode.ALIGN_CENTER ? 0 : t.getAlign() == TextNode.ALIGN_RIGHT ? 1 : -1;
        double lineHeight = d.fontSize * 1.6;
        d.multiline = d.text.indexOf('\n') >= 0 || (t.getBoxWidth() > 0 && d.h > lineHeight);
        if (set == null) {
            double spacing = t.getLineHeight() > 0 ? t.getLineHeight() : 1.2;
            d.lines = d.fontSize > 0 ? (int) Math.max(1, Math.round(d.h / (d.fontSize * spacing))) : 1;
        } else {
            d.ink = ImportSession.dbl(t.getAttribute("html.ink"), 0) * Math.abs(m.getA());
            d.lines = (int) ImportSession.dbl(t.getAttribute("html.lines"), 1);
            d.multiline = d.lines > 1;
        }
        d.role = DNode.Role.LABEL;
        return d;
    }

    private static double[] numbers(String s) {
        String[] parts = s.split(" ");
        double[] out = new double[parts.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = ImportSession.dbl(parts[i], 0);
        }
        return out;
    }

    static String clip(String s) {
        String one = s.replace('\n', ' ');
        return one.length() > 40 ? one.substring(0, 37) + "..." : one;
    }

    private static boolean same(ArtPaint a, ArtPaint b) {
        if (a instanceof SolidPaint && b instanceof SolidPaint) {
            return ((SolidPaint) a).getColor() == ((SolidPaint) b).getColor();
        }
        return a == b; // NOPMD CompareObjectsWithEquals - identity is the only cheap test left
    }

    private DNode shape(ShapeNode s, Matrix m) {
        double[] b = s.getLocalBounds();
        if (b == null) {
            return null;
        }
        DNode d = box(s, m, b);
        if (d == null) {
            return null;
        }
        List<ArtPaint> fills = s.getFills();
        int visible = 0;
        for (int i = fills.size() - 1; i >= 0; i--) {
            if (fills.get(i) != null) {
                if (visible == 0) {
                    paint(fills.get(i), d, s);
                }
                visible++;
            }
        }
        if (visible > 1) {
            // A photo under a fade, a colour under a gradient: only the stack is the look, and
            // one CSS background cannot draw it. The layer ships as an image.
            d.rasterize = true;
            session.issue("style", Issue.Severity.INFO, d, "multiple-fills",
                    "\"" + label(s) + "\" stacks " + visible + " fills; it is exported as one image.",
                    "Accept, or flatten the fills in the design to style it in CSS.");
        }
        List<StrokeStyle> strokes = s.getStrokes();
        for (int i = 0; i < strokes.size(); i++) {
            StrokeStyle st = strokes.get(i);
            if (st.isEnabled() && st.getPaint() instanceof SolidPaint && st.getWidth() > 0) {
                d.borderColor = Integer.valueOf(((SolidPaint) st.getPaint()).getColor() & 0xffffff);
                d.borderWidth = st.getWidth() * Math.abs(m.getA());
                break;
            }
        }
        String r = s.getAttribute("cornerRadius");
        if (r != null) {
            d.radius = ImportSession.dbl(r, 0) * Math.abs(m.getA());
        } else {
            d.radius = estimateRadius(s.getPath(), b) * Math.abs(m.getA());
        }
        if (visible == 0 && d.borderColor == null) {
            // Draws nothing: a mask outline or a leftover.
            return null;
        }
        boolean thin = b[2] < 3 || b[3] < 3;
        if (visible == 0 && !thin && !isClosed(s.getPath())) {
            // A stroked open path -- a callout line, a chevron -- is not a box with a border.
            d.borderColor = null;
            d.radius = 0;
            d.rasterize = true;
        } else if (s.getMask() != null) {
            // A boolean shape (subtract, intersect, difference) or a masked one: what it draws is
            // not its outline, so it ships as an image.
            d.rasterize = true;
        } else if (!isRectangular(s.getPath(), b, d.radius / Math.max(0.0001, Math.abs(m.getA())),
                d.borderColor == null ? 0 : d.borderWidth / Math.max(0.0001, Math.abs(m.getA())))) {
            // A star, a logo, an arrow: not a rectangle, so a component's background cannot
            // draw it. It ships as an image.
            d.rasterize = true;
        }
        return d;
    }

    /// The corner radius of a rounded rectangle path: how far along the diagonal the first
    /// point inside the path is, scaled to the radius that would put it there.
    static double estimateRadius(GeneralPath p, double[] b) {
        if (p == null || b[2] < 2 || b[3] < 2) {
            return 0;
        }
        double max = Math.min(b[2], b[3]) / 2;
        if (p.contains((float) (b[0] + 0.5), (float) (b[1] + 0.5))) {
            return 0;
        }
        double lo = 0;
        double hi = max;
        for (int i = 0; i < 12; i++) {
            double mid = (lo + hi) / 2;
            if (p.contains((float) (b[0] + mid), (float) (b[1] + mid))) {
                hi = mid;
            } else {
                lo = mid;
            }
        }
        // For a circular corner of radius r the diagonal enters the path at r(1 - 1/sqrt 2).
        double r = hi / 0.2929;
        return Math.min(max, Math.round(r));
    }

    /// True when the path is a rectangle or a rounded rectangle (or a circle): sample points
    /// along each edge's middle must be inside, and the centre too.
    static boolean isRectangular(GeneralPath p, double[] b, double radius) {
        return isRectangular(p, b, radius, 0);
    }

    /// `stroke` is the outline's width: the bounds include half of it outside the path.
    static boolean isRectangular(GeneralPath p, double[] b, double radius, double stroke) {
        if (p == null) {
            return true;
        }
        double inset = 0.75;
        if (stroke > 0) {
            // The layer's bounds include the outline; probe the path's own geometry.
            float[] g = p.getBounds2D();
            if (g != null && g.length >= 4 && g[2] > 0 && g[3] > 0) {
                b = new double[]{g[0], g[1], g[2], g[3]};
            }
        }
        double r = Math.min(radius, Math.min(b[2], b[3]) / 2);
        double cx = b[0] + b[2] / 2;
        double cy = b[1] + b[3] / 2;
        double[][] pts = {
            {cx, cy}, {cx, b[1] + inset}, {cx, b[1] + b[3] - inset}, {b[0] + inset, cy}, {b[0] + b[2] - inset, cy},
            {b[0] + r + b[2] * 0.1, b[1] + r + b[3] * 0.1}, {b[0] + b[2] - r - b[2] * 0.1, b[1] + b[3] - r - b[3] * 0.1},
            {b[0] + b[2] * 0.25, b[1] + b[3] / 2}, {b[0] + b[2] * 0.75, b[1] + b[3] * 0.25}
        };
        if (b[2] < 3 || b[3] < 3) {
            return true;
        }
        for (int i = 0; i < pts.length; i++) {
            if (!p.contains((float) pts[i][0], (float) pts[i][1])) {
                return false;
            }
        }
        // The probes above test points that must be inside, and a teardrop, an eye or a
        // speech bubble contains all of them: they were drawn as a rounded box. So the path's
        // coverage is also compared, over a grid, with the rounded rectangle it would be.
        int n = 20;
        int differ = 0;
        for (int iy = 0; iy < n; iy++) {
            double y = b[1] + (iy + 0.5) * b[3] / n;
            for (int ix = 0; ix < n; ix++) {
                double x = b[0] + (ix + 0.5) * b[2] / n;
                if (p.contains((float) x, (float) y) != inRoundRect(x, y, b, r)) {
                    differ++;
                }
            }
        }
        return differ <= n * n * 0.025;
    }

    private static boolean inRoundRect(double x, double y, double[] b, double r) {
        double cx = x < b[0] + r ? b[0] + r : x > b[0] + b[2] - r ? b[0] + b[2] - r : x;
        double cy = y < b[1] + r ? b[1] + r : y > b[1] + b[3] - r ? b[1] + b[3] - r : y;
        double dx = x - cx;
        double dy = y - cy;
        return dx * dx + dy * dy <= r * r + 1e-9;
    }

    private void paint(ArtPaint paint, DNode d, ArtNode n) {
        if (paint instanceof SolidPaint) {
            int c = ((SolidPaint) paint).getColor();
            d.background = Integer.valueOf(c & 0xffffff);
            d.backgroundAlpha = ((c >>> 24) & 0xff) / 255.0;
        } else if (paint instanceof GradientPaint) {
            GradientPaint gp = (GradientPaint) paint;
            int[] colors = gp.getColors();
            if (colors != null && colors.length > 0) {
                d.background = Integer.valueOf(colors[0] & 0xffffff);
                d.gradientTo = Integer.valueOf(colors[colors.length - 1] & 0xffffff);
                if (gp.getType() != GradientPaint.LINEAR || colors.length > 2) {
                    session.issue("style", Issue.Severity.WARNING, d, "gradient",
                            "\"" + label(n) + "\" has a " + (colors.length > 2 ? colors.length + "-stop " : "")
                            + (gp.getType() == GradientPaint.LINEAR ? "linear" : "radial or angular")
                            + " gradient; the CSS keeps a two-color linear one.",
                            "Accept, or rasterize the layer.");
                }
            }
        } else if (paint instanceof ImagePaint) {
            d.rasterize = true;
            d.role = DNode.Role.IMAGE;
        }
    }

    private void commonStyle(ArtNode n, DNode d) {
        if (n.getOpacity() < 0.999) {
            d.backgroundAlpha *= n.getOpacity();
            if (!d.children.isEmpty() || d.text != null) {
                session.issue("style", Issue.Severity.WARNING, d, "opacity",
                        "\"" + label(n) + "\" is " + Math.round(n.getOpacity() * 100)
                        + "% opaque; only its background keeps the transparency.",
                        "Bake the opacity into the colors.");
            }
        }
        if (n.getBlendMode() != BlendMode.NORMAL) {
            session.issue("style", Issue.Severity.WARNING, d, "blend-mode",
                    "\"" + label(n) + "\" uses the " + Text.lower(n.getBlendMode().name())
                    + " blend mode, which components cannot; it is drawn normally.",
                    "Rasterize it, or flatten the effect into the design.");
        }
        List<Effect> fx = n.getEffects();
        for (int i = 0; i < fx.size(); i++) {
            String k = fx.get(i).getKind();
            if (Effect.DROP_SHADOW.equals(k)) {
                d.shadow = true;
            } else {
                session.issue("style", Issue.Severity.WARNING, d, "effect-" + k,
                        "\"" + label(n) + "\" has a " + k + " effect with no CSS equivalent; it was dropped.",
                        "Rasterize the layer to keep it.");
            }
        }
        if (d.shadow) {
            session.issue("style", Issue.Severity.INFO, d, "shadow",
                    "\"" + label(n) + "\" has a drop shadow; the CSS uses an elevation instead.",
                    null);
        }
    }
}
