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

import com.codename1.art.ArtDocument;
import com.codename1.art.GroupNode;
import com.codename1.art.Raster;
import com.codename1.art.RasterNode;
import com.codename1.art.ShapeNode;
import com.codename1.art.SolidPaint;
import com.codename1.art.StrokeStyle;
import com.codename1.art.TextNode;
import com.codename1.art.TextRun;
import com.codename1.components.SpanLabel;
import com.codename1.ui.CN;
import com.codename1.ui.CheckBox;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Font;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.geom.GeneralPath;
import com.codename1.ui.plaf.Border;
import com.codename1.ui.plaf.RoundRectBorder;
import com.codename1.ui.plaf.Style;

/// Turns a laid-out component tree into a design document: groups for containers,
/// rectangles for backgrounds and borders, text layers for text, pictures for icons.
///
/// It is the other half of the round trip that proves the importer: a form whose structure
/// is known is exported, imported back, and the result is compared with the original.
/// [#setStripNames] removes every hint a name would give, so what is measured is how much
/// the heuristics recover from geometry and style alone -- the situation of a design file
/// drawn by hand.
public final class FormExporter {
    private boolean stripNames;
    private int counter;

    /// When true, layers get the generic names a design tool gives ("Rectangle 3", "Group 2")
    /// instead of the components' names.
    public void setStripNames(boolean stripNames) {
        this.stripNames = stripNames;
    }

    /// Exports `root`, which must be laid out, at one design pixel per device pixel.
    public ArtDocument export(Component root) {
        ArtDocument doc = new ArtDocument(root.getWidth(), root.getHeight());
        doc.setTitle(root.getName() == null ? "Design" : root.getName());
        GroupNode frame = group(root, root);
        frame.setAttribute("sourceType", "artboard");
        doc.getRoot().getChildren().add(frame);
        return doc;
    }

    private String name(Component c, String generic) {
        if (!stripNames && c.getName() != null) {
            return c.getName();
        }
        counter++;
        return generic + " " + counter;
    }

    private GroupNode group(Component c, Component root) {
        int x = c.getAbsoluteX() - root.getAbsoluteX();
        int y = c.getAbsoluteY() - root.getAbsoluteY();
        GroupNode g = new GroupNode();
        g.setName(c == root ? (c.getName() == null ? "Screen" : c.getName()) : name(c, "Group")); // NOPMD CompareObjectsWithEquals
        g.setFrame(x, y, c.getWidth(), c.getHeight(), c == root); // NOPMD CompareObjectsWithEquals
        background(c, g, x, y);
        if (c instanceof Container && !(c instanceof SpanLabel)) {
            Container k = (Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                Component ch = k.getComponentAt(i);
                if (ch.isVisible() && ch.getWidth() > 0 && ch.getHeight() > 0) {
                    g.getChildren().add(group(ch, root));
                }
            }
        } else {
            content(c, g, x, y);
        }
        return g;
    }

    private void background(Component c, GroupNode g, int x, int y) {
        Style s = c.getStyle();
        Border b = s.getBorder();
        int alpha = s.getBgTransparency() & 0xff;
        float radius = 0;
        int strokeColor = 0;
        float stroke = 0;
        if (b instanceof RoundRectBorder) {
            RoundRectBorder r = (RoundRectBorder) b;
            radius = CN.convertToPixels(r.getCornerRadius());
            if (r.getStrokeOpacity() > 0 && r.getStrokeThickness() > 0) {
                strokeColor = (r.getStrokeOpacity() << 24) | (r.getStrokeColor() & 0xffffff);
                stroke = Math.max(1, r.isStrokeMM() ? CN.convertToPixels(r.getStrokeThickness()) : r.getStrokeThickness());
            }
        }
        if (alpha == 0 && stroke == 0) {
            return;
        }
        GeneralPath p = new GeneralPath();
        if (radius > 0) {
            roundRect(p, x, y, c.getWidth(), c.getHeight(), radius);
        } else {
            p.moveTo(x, y);
            p.lineTo(x + c.getWidth(), y);
            p.lineTo(x + c.getWidth(), y + c.getHeight());
            p.lineTo(x, y + c.getHeight());
            p.closePath();
        }
        ShapeNode shape = new ShapeNode(p);
        shape.setName(stripNames ? "Rectangle " + (++counter) : "Background");
        if (alpha > 0) {
            shape.getFills().add(new SolidPaint((alpha << 24) | (s.getBgColor() & 0xffffff)));
        }
        if (stroke > 0) {
            shape.getStrokes().add(new StrokeStyle(new SolidPaint(strokeColor), stroke));
        }
        g.getChildren().add(shape);
    }

    /// A rounded rectangle; quadratic corners are close enough for a design file.
    static void roundRect(GeneralPath p, double x, double y, double w, double h, double r) {
        r = Math.min(r, Math.min(w, h) / 2);
        p.moveTo(x + r, y);
        p.lineTo(x + w - r, y);
        p.quadTo(x + w, y, x + w, y + r);
        p.lineTo(x + w, y + h - r);
        p.quadTo(x + w, y + h, x + w - r, y + h);
        p.lineTo(x + r, y + h);
        p.quadTo(x, y + h, x, y + h - r);
        p.lineTo(x, y + r);
        p.quadTo(x, y, x + r, y);
        p.closePath();
    }

    private void content(Component c, GroupNode g, int x, int y) {
        Style s = c.getStyle();
        int left = x + s.getPaddingLeftNoRTL();
        int innerW = c.getWidth() - s.getHorizontalPadding();
        if (c instanceof SpanLabel) {
            SpanLabel sl = (SpanLabel) c;
            text(g, sl.getText(), sl.getTextAllStyles().getFont(), sl.getTextUnselectedStyle().getFgColor(), left,
                    y + s.getPaddingTop(), innerW, true, TextNode.ALIGN_LEFT, c.getHeight());
            return;
        }
        if (c instanceof Label) {
            Label l = (Label) c;
            Image icon = l.getIcon();
            int textX = left;
            if (c instanceof CheckBox) {
                int box = Math.max(8, s.getFont().getHeight() * 3 / 4);
                int by = y + (c.getHeight() - box) / 2;
                GeneralPath p = new GeneralPath();
                roundRect(p, left, by, box, box, box / 6f);
                ShapeNode sq = new ShapeNode(p);
                sq.setName(stripNames ? "Rectangle " + (++counter) : "Check");
                sq.getStrokes().add(new StrokeStyle(new SolidPaint(0xff000000 | (s.getFgColor() & 0xffffff)),
                        Math.max(1, box / 8f)));
                g.getChildren().add(sq);
                textX += box + s.getFont().getHeight() / 3;
            } else if (icon != null) {
                int[] px = icon.getRGB();
                RasterNode r = new RasterNode(new Raster(left, y + (c.getHeight() - icon.getHeight()) / 2,
                        icon.getWidth(), icon.getHeight(), px));
                r.setName(stripNames ? "Bitmap " + (++counter) : "Icon");
                g.getChildren().add(r);
                textX += icon.getWidth() + l.getGap();
            }
            String t = l.getText();
            if (t != null && t.length() > 0) {
                int align = TextNode.ALIGN_LEFT;
                int a = s.getAlignment();
                if (a == Component.CENTER) {
                    align = TextNode.ALIGN_CENTER;
                } else if (a == Component.RIGHT) {
                    align = TextNode.ALIGN_RIGHT;
                }
                text(g, t, s.getFont(), s.getFgColor(), textX, y, x + c.getWidth() - s.getPaddingRightNoRTL() - textX,
                        false, align, c.getHeight());
            }
            return;
        }
        if (c instanceof TextArea) {
            TextArea ta = (TextArea) c;
            String t = ta.getText();
            int color = s.getFgColor();
            if ((t == null || t.length() == 0) && ta.getHint() != null) {
                t = ta.getHint();
                color = ta.getHintLabel() != null ? ta.getHintLabel().getStyle().getFgColor() : 0x888888;
            }
            if (t != null && t.length() > 0) {
                text(g, t, s.getFont(), color, left, y, innerW, false, TextNode.ALIGN_LEFT, c.getHeight());
            }
        }
    }

    private void text(GroupNode g, String t, Font f, int color, int x, int y, int width, boolean wrap, int align,
                      int height) {
        TextNode tn = new TextNode();
        float size = f.getHeight() * 0.8f;
        TextRun run = new TextRun(t, f.getFace() == Font.FACE_MONOSPACE ? "Monospace" : null, size,
                new SolidPaint(0xff000000 | (color & 0xffffff)));
        run.setBold((f.getStyle() & Font.STYLE_BOLD) != 0);
        run.setItalic((f.getStyle() & Font.STYLE_ITALIC) != 0);
        tn.getRuns().add(run);
        double baseline = wrap ? y + f.getAscent() : y + (height - f.getHeight()) / 2.0 + f.getAscent();
        double tx = x;
        if (!wrap && align == TextNode.ALIGN_CENTER) {
            tx = x + width / 2.0;
        } else if (!wrap && align == TextNode.ALIGN_RIGHT) {
            tx = x + width;
        }
        tn.setPosition(tx, baseline);
        tn.setAlign(align);
        if (wrap) {
            tn.setBoxWidth(width);
        }
        tn.setName(stripNames ? (t.length() > 20 ? t.substring(0, 20) : t) : "Text");
        g.getChildren().add(tn);
    }
}
