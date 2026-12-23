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

import com.codename1.components.SpanLabel;
import com.codename1.components.Switch;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.ButtonGroup;
import com.codename1.ui.CheckBox;
import com.codename1.ui.FontImage;
import com.codename1.ui.RadioButton;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codename1.ui.layouts.Layout;
import com.codename1.ui.plaf.Style;
import java.util.LinkedHashMap;
import java.util.Map;

/// Builds the live components of the preview. Every component is named after its node id,
/// so a click in the preview selects the node, and the fidelity check finds each node's
/// component.
final class LiveSink implements Sink {
    private final ImportSession session;
    private final ButtonGroup radios = new ButtonGroup();
    private final Map<String, Image> images;
    final Map<String, Component> byNode = new LinkedHashMap<String, Component>();

    LiveSink(ImportSession session, Map<String, Image> images) {
        this.session = session;
        this.images = images;
    }

    float mm(double px) {
        return (float) (px / session.getEffectiveScale() * StyleStage.MM_PER_DP);
    }

    private Image image(DNode n) {
        Image img = n.imageName == null ? null : images.get(n.imageName);
        if (img == null) {
            return null;
        }
        int w = Math.max(1, CN.convertToPixels(mm(n.w)));
        int h = Math.max(1, CN.convertToPixels(mm(n.h)));
        return img.scaled(w, h);
    }

    @Override
    public Object leaf(DNode n, DNode parent) {
        Component c;
        DNode t = StyleStage.textChild(n);
        String text = t == null ? "" : t.text;
        if (parent != null && parent.role == DNode.Role.TABS) {
            Button b = new Button(text);
            DNode icon = firstPicture(n);
            if (icon != null) {
                b.setIcon(image(icon));
            }
            b.setTextPosition(Component.BOTTOM);
            c = b;
        } else {
            switch (n.role) {
                case BUTTON: {
                    Button b = new Button(text);
                    DNode icon = firstPicture(n);
                    if (icon != null) {
                        b.setIcon(image(icon));
                    }
                    c = b;
                    break;
                }
                case TEXT_FIELD: {
                    TextField f = new TextField("", text, 20, TextField.ANY);
                    if (n.multiline) {
                        f.setSingleLineTextArea(false);
                        f.setRows(rows(n));
                        f.setGrowByContent(false);
                        f.setVerticalAlignment(com.codename1.ui.Component.TOP);
                    }
                    if (n.uiid != null && f.getHintLabel() != null) {
                        f.getHintLabel().setUIID(n.uiid + "Hint");
                    }
                    c = f;
                    break;
                }
                case SWITCH:
                    c = new Switch();
                    break;
                case CHECKBOX: {
                    DNode icon = firstPicture(n);
                    // A drawn square or ring is the check box's own box, which the theme draws;
                    // only a picture of something else makes the control a picture toggle.
                    boolean picture = icon != null && !boxLike(icon, t);
                    if (n.radio) {
                        // The theme draws the ring; a drawn dot in it says which one is chosen.
                        RadioButton rb = RadioButton.createToggle(text, radios);
                        int[] ink = radioInk(n);
                        radioIcons(rb, mm(icon == null ? n.h : icon.h), ink[0], ink[1]);
                        rb.setSelected(picture);
                        c = rb;
                        break;
                    }
                    CheckBox cb = picture ? CheckBox.createToggle(text) : new CheckBox(text);
                    if (picture) {
                        cb.setIcon(image(icon));
                    }
                    c = cb;
                    break;
                }
                case LABEL:
                    if (n.multiline) {
                        SpanLabel sl = new SpanLabel(n.text);
                        sl.setTextUIID(n.uiid);
                        sl.setUIID("Container");
                        c = sl;
                    } else {
                        c = new Label(n.text);
                    }
                    break;
                case DIVIDER:
                    c = new Container();
                    break;
                default: {
                    Image img = image(n);
                    c = img != null ? new Label(img) : bare(n) ? new Container() : new Label();
                }
            }
        }
        if (!(c instanceof SpanLabel) && n.uiid != null) {
            c.setUIID(n.uiid);
        }
        if (c instanceof Switch) {
            int[] ink = switchInk(n);
            switchInk((Switch) c, ink[0], ink[1]);
        }
        c.setName(n.id);
        byNode.put(n.id, c);
        return c;
    }

    /// Whether a leaf is a painted shape with nothing in it: a stripe, a dot, a swatch.
    static boolean bare(DNode n) {
        return n.children.isEmpty() && n.text == null && n.imageName == null && !n.rasterize
                && (n.role == DNode.Role.CONTAINER || n.role == DNode.Role.CARD || n.role == DNode.Role.LIST_ITEM);
    }

    /// Whether a check box's picture is just its box: an empty outlined square, about as tall
    /// as its caption. A filled ring, a tick or a styled dot is the design's own look, kept.
    /// A ring and a ring with a dot, the design's size, in the control's colour: the theme's
    /// own radio is a square on some themes, and the design drew a ring.
    /// The icons are made from a style of their own: the control's is the theme's toggle
    /// style at this point, whose opaque background the icon would bake in.
    static void radioIcons(RadioButton rb, float mm, int ring, int dot) {
        com.codename1.ui.plaf.Style s = new com.codename1.ui.plaf.Style();
        s.setBgTransparency(0);
        s.setFgColor(ring);
        rb.setIcon(FontImage.createMaterial(FontImage.MATERIAL_RADIO_BUTTON_UNCHECKED, s, mm));
        com.codename1.ui.plaf.Style on = new com.codename1.ui.plaf.Style(s);
        on.setFgColor(dot);
        rb.setPressedIcon(FontImage.createMaterial(FontImage.MATERIAL_RADIO_BUTTON_CHECKED, on, mm));
    }

    /// The ring's colour and the chosen dot's, from the drawing: the first stroke and the
    /// first fill inside the radio button. A light grey ring when nothing says otherwise.
    /// A switch draws its track in the background colour and its thumb in the foreground,
    /// unselected when off and selected when on. The design's UIID is the switch's box, whose
    /// colours were both dark, so the switch drew black on black: the track and thumb come
    /// from the design's own shapes instead, and "on" swaps them so the change shows.
    static int[] switchInk(DNode n) {
        Integer track = n.background;
        Integer thumb = null;
        for (int i = 0; i < n.children.size(); i++) {
            DNode k = n.children.get(i);
            if (k.w <= n.h * 1.3 && thumb == null) {
                thumb = first(k, false);
            } else if (track == null) {
                track = k.background;
                if (thumb == null) {
                    int[] inner = switchInk(k);
                    thumb = inner[1] == NO_THUMB ? null : Integer.valueOf(inner[1]);
                }
            }
        }
        return new int[] {track == null ? 0x3a3a3a : track.intValue(), thumb == null ? NO_THUMB : thumb.intValue()};
    }

    private static final int NO_THUMB = 0x9e9e9e;

    static void switchInk(Switch sw, int track, int thumb) {
        Style off = sw.getUnselectedStyle();
        off.setBgColor(track);
        off.setFgColor(thumb);
        Style on = sw.getSelectedStyle();
        on.setBgColor(thumb);
        on.setFgColor(0xffffff);
    }

    static int[] radioInk(DNode n) {
        Integer ring = first(n, true);
        Integer dot = first(n, false);
        int r = ring == null ? 0xcccccc : ring.intValue();
        return new int[] {r, dot == null ? r : dot.intValue()};
    }

    private static Integer first(DNode n, boolean stroke) {
        Integer v = stroke ? (n.borderWidth > 0 ? n.borderColor : null) : n.background;
        for (int i = 0; v == null && i < n.children.size(); i++) {
            v = first(n.children.get(i), stroke);
        }
        return v;
    }

    static boolean boxLike(DNode icon, DNode caption) {
        double line = caption == null ? 24 : Math.max(caption.h, 8);
        boolean square = Math.abs(icon.w - icon.h) <= Math.max(2, icon.w * 0.15) && icon.h <= line * 1.5;
        boolean outline = icon.borderColor != null && (icon.background == null || icon.backgroundAlpha < 0.05)
                && icon.children.isEmpty() && icon.radius < icon.w / 3;
        return square && outline;
    }

    private static DNode firstPicture(DNode n) {
        // A tab that is only an icon is its own picture.
        if (n.imageName != null && n.rasterize) {
            return n;
        }
        for (int i = 0; i < n.children.size(); i++) {
            DNode c = n.children.get(i);
            if (c.imageName != null) {
                return c;
            }
            DNode d = firstPicture(c);
            if (d != null) {
                return d;
            }
        }
        return null;
    }

    /// The lines a multi-line field shows: as many of its text's lines as its box holds.
    static int rows(DNode n) {
        double size = 14;
        for (int i = 0; i < n.children.size(); i++) {
            if (n.children.get(i).fontSize > 0) {
                size = n.children.get(i).fontSize;
            }
        }
        double inner = n.h - n.padding[0] - n.padding[2];
        return Math.max(2, (int) Math.floor(inner / (size * 1.4)));
    }

    static Layout layout(DNode n, int columns) {
        switch (n.layout) {
            case BOX_X:
                return n.centerMain ? BoxLayout.xCenter() : BoxLayout.x();
            case BORDER: {
                BorderLayout b = new BorderLayout();
                if (n.centerAbsolute) {
                    b.setCenterBehavior(BorderLayout.CENTER_BEHAVIOR_CENTER_ABSOLUTE);
                }
                return b;
            }
            case GRID:
                return new GridLayout((n.children.size() + columns - 1) / columns, columns);
            case LAYERED:
                return new LayeredLayout();
            case FLOW:
                return new FlowLayout();
            default:
                return n.centerMain ? BoxLayout.yCenter() : BoxLayout.y();
        }
    }

    @Override
    public Object container(DNode n, int columns) {
        Container c = new Container(layout(n, columns));
        if (n.uiid != null) {
            c.setUIID(n.uiid);
        }
        if (n.imageBackground && n.imageName != null) {
            Image img = images.get(n.imageName);
            if (img != null) {
                // A CSS border paints its own background over the picture; the picture already
                // has the design's corners and outline.
                c.getAllStyles().setBorder(com.codename1.ui.plaf.Border.createEmpty());
                c.getAllStyles().setBgImage(img);
                c.getAllStyles().setBackgroundType(Style.BACKGROUND_IMAGE_SCALED_FILL);
            }
        }
        if (n.scrolls) {
            c.setScrollableY(session.scrollable);
        }
        if (n.scrollX) {
            c.setScrollableX(true);
        }
        c.setName(n.id);
        byNode.put(n.id, c);
        return c;
    }

    @Override
    public void add(Object parent, DNode parentNode, Object child, DNode childNode, String constraint,
                    double[] margins, int wrap) {
        Container p = (Container) parent;
        Component c = (Component) child;
        Component added = c;
        if (wrap != 0) {
            Container w = new Container(wrap == 4 ? BoxLayout.yCenter() : wrap == 5 ? BoxLayout.y()
                    : new FlowLayout(wrap == 2 ? Component.CENTER : wrap == 3 ? Component.RIGHT : Component.LEFT));
            w.setUIID("Container");
            w.add(c);
            added = w;
        }
        Style s = added.getAllStyles();
        // UNIT_TYPE_DIPS is millimetres, despite the name.
        s.setMarginUnit(Style.UNIT_TYPE_DIPS);
        s.setMargin(mm(margins[0]), mm(margins[2]), mm(margins[3]), mm(margins[1]));
        if (constraint != null) {
            p.add(borderConstraint(constraint), added);
        } else {
            p.add(added);
        }
    }

    /// The engine names slots NORTH, CENTER...; BorderLayout's constants are "North", "Center".
    static String borderConstraint(String slot) {
        if ("NORTH".equals(slot)) {
            return BorderLayout.NORTH;
        }
        if ("SOUTH".equals(slot)) {
            return BorderLayout.SOUTH;
        }
        if ("EAST".equals(slot)) {
            return BorderLayout.EAST;
        }
        if ("WEST".equals(slot)) {
            return BorderLayout.WEST;
        }
        return BorderLayout.CENTER;
    }

    @Override
    public void layered(Object parent, Object child, double[] insets) {
        Container p = (Container) parent;
        Component c = (Component) child;
        LayeredLayout ll = (LayeredLayout) p.getLayout();
        ll.setInsets(c, inset(insets[0]) + " " + inset(insets[1]) + " " + inset(insets[2]) + " " + inset(insets[3]));
    }

    @Override
    public void overlay(Object scrim, DNode n) {
        final Container c = (Container) scrim;
        c.addPointerReleasedListener(e -> {
            int x = e.getX() - c.getAbsoluteX() + c.getX();
            int y = e.getY() - c.getAbsoluteY() + c.getY();
            if (c.getComponentAt(e.getX(), e.getY()) == c && c.contains(x, y)) { // NOPMD CompareObjectsWithEquals - the layer itself
                c.setVisible(false);
                c.getParent().repaint();
            }
        });
    }

    private String inset(double px) {
        return px < 0 ? "auto" : Text.num(mm(px)) + "mm";
    }
}
