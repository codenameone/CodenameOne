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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Stage 6: turns each node's look into a CSS rule and a UIID.
///
/// Nodes that look the same share one UIID, so ten list rows make one `ItemRow` rule and not
/// ten. Sizes become millimetres through the design scale, so the form keeps its proportions
/// at any density. What CSS cannot say -- blend modes, inner shadows, a third gradient stop,
/// a font the app does not ship -- has already been raised as an issue by the stage that saw
/// it; this stage raises the font ones.
final class StyleStage {
    static final String STAGE = "style";
    /// Millimetres per density independent pixel (1/160 inch).
    static final double MM_PER_DP = 25.4 / 160;
    /// No border, and none of the native theme's. The width is there because a `none` without
    /// one keeps the medium width in the runtime compiler, which draws a background that much
    /// inside the component: the preview would show every box smaller than the app does.
    private static final String NO_BORDER = "0px none";
    private final ImportSession session;
    private final Map<String, String> uiidByKey = new LinkedHashMap<String, String>();
    private final Map<String, String> ruleByUiid = new LinkedHashMap<String, String>();
    private final List<String> usedUiids = new ArrayList<String>();
    private final List<String> fontsWarned = new ArrayList<String>();
    private final Map<Integer, Integer> palette = new LinkedHashMap<Integer, Integer>();
    private String prefix;

    StyleStage(ImportSession session) {
        this.session = session;
    }

    /// Assigns UIIDs below `root`; returns the CSS for every UIID assigned so far.
    void run(DNode root, String classStem) {
        prefix = classStem;
        visit(root, null);
        contrast(root, null);
    }

    /// Text drawn in nearly the colour behind it is invisible on the device, and almost
    /// always a design slip: a light theme's symbol reused on a dark screen keeps its black
    /// text. The form reproduces the design, so it is reported rather than repainted.
    private void contrast(DNode n, Integer behind) {
        if (n.excluded) {
            return;
        }
        Integer bg = n.background != null && n.backgroundAlpha > 0.5 && n.gradientTo == null ? n.background : behind;
        if (n.text != null && n.text.trim().length() > 0 && n.foreground != null && bg != null && !n.rasterize
                && ratio(n.foreground.intValue(), bg.intValue()) < 1.5) {
            String shown = n.text.length() > 30 ? n.text.substring(0, 30) + "..." : n.text;
            session.issue(STAGE, Issue.Severity.WARNING, n, "contrast",
                    "\"" + shown + "\" is drawn in " + Text.hex(n.foreground.intValue()) + " on "
                            + Text.hex(bg.intValue()) + "; it cannot be read",
                    "Fix the text colour in the design, or give it one in the CSS.");
        }
        for (int i = 0; i < n.children.size(); i++) {
            contrast(n.children.get(i), bg);
        }
    }

    /// The WCAG contrast ratio of two colours, 1 to 21.
    static double ratio(int a, int b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(int rgb) {
        return 0.2126 * channel((rgb >> 16) & 0xff) + 0.7152 * channel((rgb >> 8) & 0xff) + 0.0722 * channel(rgb & 0xff);
    }

    private static double channel(int c) {
        double v = c / 255.0;
        return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    String css() {
        StringBuilder sb = new StringBuilder();
        sb.append("/* Generated by Codename One Design Import from ").append(Text.cssComment(session.getSourceName()))
                .append(".\n   Sizes are millimetres at ").append(Text.num(session.getEffectiveScale()))
                .append(" design px per dp. Edit freely; a regenerate overwrites this file. */\n\n");
        if (!palette.isEmpty()) {
            sb.append(":root {\n");
            int i = 1;
            for (Map.Entry<Integer, Integer> e : palette.entrySet()) {
                if (e.getValue().intValue() >= 2) {
                    sb.append("    --").append(prefix.length() == 0 ? "c" : Text.lower(prefix)).append("-color-").append(i++)
                            .append(": ").append(Text.hex(e.getKey().intValue())).append(";\n");
                }
            }
            sb.append("}\n\n");
        }
        for (Map.Entry<String, String> e : ruleByUiid.entrySet()) {
            sb.append(e.getKey()).append(" {\n").append(e.getValue()).append("}\n\n");
        }
        return sb.toString();
    }

    /// The hint a field shows looks like the text the design drew in it, not like the theme's
    /// faint italic hint: the design's colour, and the field's own font and inset, on nothing.
    static String hintRule(String fieldRule, Integer color) {
        StringBuilder sb = new StringBuilder();
        String[] lines = fieldRule.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i].trim();
            if (l.startsWith("padding:")) {
                // The field's inset on the left and none to spare on the right: the room after
                // the text is the field's, and would cut the hint short.
                String[] v = l.substring(8).replace(";", "").trim().split(" ");
                if (v.length == 4) {
                    l = "padding: " + v[0] + " " + v[3] + " " + v[2] + " " + v[3] + ";";
                }
                sb.append("    ").append(l).append('\n');
            } else if (l.startsWith("color:")) {
                sb.append("    ").append(color == null ? l : "color: " + Text.hex(color.intValue()) + ";").append('\n');
            } else if (l.startsWith("font-") || l.startsWith("text-align:")) {
                sb.append("    ").append(l).append('\n');
            }
        }
        sb.append("    background-color: transparent;\n    border: " + NO_BORDER + ";\n    margin: 0;\n");
        return sb.toString();
    }

    Map<String, String> rules() {
        return ruleByUiid;
    }

    private void visit(DNode n, DNode parent) {
        if (n.role != DNode.Role.SPACER) {
            String rule = rule(n, parent);
            String hint = n.role == DNode.Role.TEXT_FIELD && textChild(n) != null ? hintRule(rule, textChild(n).foreground) : "";
            String key = n.role.name() + "|" + rule + hint;
            ImportSession.Override o = session.overrides.get(n.id);
            String uiid = o != null && o.uiid != null ? o.uiid : uiidByKey.get(key);
            if (uiid == null) {
                uiid = unique(prefix + Text.pascal(baseName(n)));
                uiidByKey.put(key, uiid);
            }
            if (!ruleByUiid.containsKey(uiid)) {
                ruleByUiid.put(uiid, rule);
                if (hint.length() > 0) {
                    ruleByUiid.put(uiid + "Hint", hint);
                }
            }
            n.uiid = uiid;
        }
        boolean buttonLike = n.role == DNode.Role.BUTTON || n.role == DNode.Role.TEXT_FIELD;
        if (!buttonLike) {
            for (int i = 0; i < n.children.size(); i++) {
                visit(n.children.get(i), n);
            }
        }
    }

    private static String baseName(DNode n) {
        if (n.role == DNode.Role.SCREEN) {
            return "Screen";
        }
        if (!Text.isGenericName(n.name) && n.name.length() <= 30) {
            return n.name;
        }
        if (n.role == DNode.Role.LABEL && n.fontSize > 0) {
            return n.fontSize >= 22 ? "Heading" : n.fontSize <= 12.5 ? "Caption" : "Text";
        }
        return Text.lower(n.role.name()).replace('_', ' ');
    }

    private String unique(String base) {
        String u = base;
        int k = 2;
        while (usedUiids.contains(u)) {
            u = base + k++;
        }
        usedUiids.add(u);
        return u;
    }

    String mm(double px) {
        double v = px / session.getEffectiveScale() * MM_PER_DP;
        return v == 0 ? "0" : Text.num(v) + "mm";
    }

    /// The node whose text a button or field shows.
    static DNode textChild(DNode n) {
        if (n.text != null) {
            return n;
        }
        for (int i = 0; i < n.children.size(); i++) {
            DNode t = textChild(n.children.get(i));
            if (t != null) {
                return t;
            }
        }
        return null;
    }

    private String rule(DNode n, DNode parent) {
        StringBuilder sb = new StringBuilder();
        DNode t = n.text != null ? n : n.role == DNode.Role.BUTTON || n.role == DNode.Role.TEXT_FIELD
                || n.role == DNode.Role.CHECKBOX || n.role == DNode.Role.SWITCH ? textChild(n) : null;
        if (n.background != null && n.backgroundAlpha > 0.02 && !n.imageBackground) {
            color(n.background.intValue());
            if (n.backgroundAlpha < 0.98) {
                int c = n.background.intValue();
                prop(sb, "background-color", "rgba(" + ((c >> 16) & 0xff) + "," + ((c >> 8) & 0xff) + "," + (c & 0xff)
                        + "," + Text.num(n.backgroundAlpha) + ")");
            } else {
                prop(sb, "background-color", Text.hex(n.background.intValue()));
            }
            if (n.gradientTo != null && n.gradientTo.intValue() != n.background.intValue()) {
                prop(sb, "background-image", "linear-gradient(to bottom, " + Text.hex(n.background.intValue()) + ", "
                        + Text.hex(n.gradientTo.intValue()) + ")");
            }
        } else {
            prop(sb, "background-color", "transparent");
        }
        if (n.imageBackground) {
            // The picture carries its own corners and outline; a CSS border would paint its own
            // background over it.
            prop(sb, "border", NO_BORDER);
        } else if (n.borderColor != null && n.borderWidth > 0) {
            color(n.borderColor.intValue());
            // Millimetres: the runtime CSS compiler refuses a fractional px thickness.
            prop(sb, "border", mm(Math.max(n.borderWidth, session.getEffectiveScale() * 0.5)) + " solid "
                    + Text.hex(n.borderColor.intValue()));
        } else {
            prop(sb, "border", NO_BORDER);
        }
        if (n.radius > 0.5 && !n.imageBackground && (n.background != null || n.borderColor != null)) {
            prop(sb, "border-radius", mm(Math.min(n.radius, Math.min(n.w, n.h) / 2)));
        }
        if (n.shadow && !n.imageBackground) {
            prop(sb, "box-shadow", "0 " + mm(2) + " " + mm(6) + " rgba(0,0,0,0.2)");
        }
        if (t != null) {
            // What is typed into a field, where the design says it differs from the hint.
            String typed = n.role == DNode.Role.TEXT_FIELD && n.source != null ? n.source.getAttribute("textColor") : null;
            if (typed != null || t.foreground != null) {
                int ink = typed != null ? (int) ImportSession.dbl(typed, 0) : t.foreground.intValue();
                color(ink & 0xffffff);
                prop(sb, "color", Text.hex(ink));
            }
            prop(sb, "font-family", "\"" + nativeFont(t) + "\"");
            if (t.fontSize > 0) {
                prop(sb, "font-size", mm(t.fontSize));
            }
            if (t.underline) {
                prop(sb, "text-decoration", "underline");
            }
            int align = t == n ? t.textAlign : textAlignInBox(n, t);
            if (n.role == DNode.Role.CHECKBOX || n.role == DNode.Role.SWITCH) {
                // The caption follows its box; where it sits in the row is the row's business.
                align = -1;
            }
            prop(sb, "text-align", align == 0 ? "center" : align == 1 ? "right" : "left");
        }
        // Padding: a container's is its content inset; a button's or field's is where its
        // text sits inside its box; a label has none of its own.
        double[] pad = n.padding;
        if (t == null && n.isContainer() && n.children.size() == 1 && n.children.get(0).text != null
                && n.children.get(0).w < n.w) {
            DNode only = n.children.get(0);
            pad = pad.clone();
            if (n.w >= only.w * 2) {
                // A bar around one centred title: the title stretches and centres itself, so
                // the inset only has to leave the text its headroom.
                double spare = Math.max(0, n.w - only.w * 1.3) / 2;
                pad[1] = Math.min(pad[1], spare);
                pad[3] = Math.min(pad[3], spare);
            } else {
                // A pill or badge hugging its text: it grows with the text, so the design's
                // inset stays whole. The text box's line spacing is uneven above and below,
                // and the text reads as centred in the design, so it is centred here too.
                double v = (pad[0] + pad[2]) / 2;
                pad[0] = v;
                pad[2] = v;
            }
        }
        if (t != null && t != n) { // NOPMD CompareObjectsWithEquals - identity
            pad = new double[]{Math.max(0, t.y - n.y), Math.max(0, n.right() - t.right()),
                Math.max(0, n.bottom() - t.bottom()), Math.max(0, t.x - n.x)};
            // The room around the caption is the design's font's leftover. A device font set a
            // little wider would be cut short by it, so the caption keeps 30% headroom inside
            // the design's width: the box stays its size, and the text has room to grow.
            double spare = Math.max(0, (n.w - t.w * 1.3));
            int align = n.role == DNode.Role.CHECKBOX || n.role == DNode.Role.SWITCH ? -1 : textAlignInBox(n, t);
            if (align == 0) {
                double side = Math.min(Math.min(pad[1], pad[3]), spare / 2);
                pad[1] = side;
                pad[3] = side;
            } else if (align < 0) {
                pad[3] = Math.min(pad[3], spare);
                pad[1] = Math.min(pad[1], spare - pad[3]);
            } else {
                pad[1] = Math.min(pad[1], spare);
                pad[3] = Math.min(pad[3], spare - pad[1]);
            }
            if (n.role == DNode.Role.CHECKBOX || n.role == DNode.Role.SWITCH) {
                // The space beside the caption is the row's, not the control's: the theme draws
                // the box and its gap, and padding there would squeeze the caption out.
                pad[1] = 0;
                pad[3] = 0;
            }
            if (n.role == DNode.Role.BUTTON && FormWalker.hugs(n, parent)) {
                hug(n, t, align, pad);
            }
            // What is in the component is a line of its font, or a picture taller than that.
            pad[0] = Math.max(0, (n.h - Math.max(fontHeight(t), pictureHeight(n))) / 2);
            pad[2] = pad[0];
        } else if (LiveSink.bare(n)) {
            // Nothing in it gives it a size, so its padding does.
            pad = new double[]{n.h / 2, n.w / 2, n.h / 2, n.w / 2};
        } else if (n.role == DNode.Role.DIVIDER) {
            double half = Math.min(n.w, n.h) / 2;
            pad = n.w >= n.h ? new double[]{half, 0, half, 0} : new double[]{0, half, 0, half};
        } else if (n.text != null) {
            // The design's line spacing, which is the same above and below a line.
            double lead = Math.max(0, (n.h - n.lines * fontHeight(n)) / 2);
            pad = new double[]{lead, 0, lead, 0};
        } else if (!n.isContainer()) {
            pad = new double[4];
        }
        prop(sb, "padding", mm(pad[0]) + " " + mm(pad[1]) + " " + mm(pad[2]) + " " + mm(pad[3]));
        prop(sb, "margin", "0");
        return sb.toString();
    }

    /// The height a device gives a line of a font: its ascent and descent, which Roboto and
    /// San Francisco both put a little under a fifth over the font's size.
    private static double fontHeight(DNode t) {
        return t.fontSize > 0 ? Math.min(t.h, t.fontSize * 1.18) : t.h;
    }

    private static double pictureHeight(DNode n) {
        double h = 0;
        for (DNode c : n.children) {
            h = Math.max(h, c.imageName != null || c.rasterize ? c.h : pictureHeight(c));
        }
        return h;
    }

    /// The side padding of a button that is as wide as its caption: all of the design's, since
    /// nothing else makes it as wide as it was drawn.
    private static void hug(DNode n, DNode t, int align, double[] pad) {
        double words = t.ink > 0 ? t.ink : t.w;
        double left = align < 0 ? t.x - n.x : align > 0 ? n.w - (n.right() - t.right()) - words : (n.w - words) / 2;
        double right = n.w - left - words;
        for (DNode c : n.children) {
            if (c.rasterize || c.imageName != null) {
                // A picture beside the caption is part of what the padding goes around.
                left = Math.min(left, c.x - n.x);
                right = Math.min(right, n.right() - c.right());
            }
        }
        pad[1] = Math.max(0, right);
        pad[3] = Math.max(0, left);
    }

    private static int textAlignInBox(DNode box, DNode t) {
        double centreDiff = Math.abs((t.x + t.w / 2) - (box.x + box.w / 2));
        if (centreDiff <= Math.max(3, box.w * 0.06)) {
            return 0;
        }
        // Text set off to one side but far from both edges is a centred caption drawn a little
        // off (a button's text nudged by an icon that is not there): aligned text hugs its edge.
        double near = Math.min(t.x - box.x, box.right() - t.right());
        if (near > box.w * 0.25) {
            return 0;
        }
        return t.x - box.x > box.right() - t.right() ? 1 : -1;
    }

    private void color(int rgb) {
        Integer k = Integer.valueOf(rgb & 0xffffff);
        Integer c = palette.get(k);
        palette.put(k, Integer.valueOf(c == null ? 1 : c.intValue() + 1));
    }

    private String nativeFont(DNode t) {
        String fam = t.fontFamily == null ? "" : Text.lower(t.fontFamily);
        boolean bold = t.bold || Text.hasWord(fam, new String[]{"bold", "semibold", "heavy", "black", "medium"});
        boolean light = Text.hasWord(fam, new String[]{"light", "thin"});
        boolean known = fam.length() == 0 || Text.hasWord(fam, new String[]{"sf pro", "sf-pro", "sfpro", "san francisco",
            "roboto", "helvetica", "arial", "system", "-apple-system", "segoe", "sans-serif", "sans serif", ".sf"});
        if (!known && !fontsWarned.contains(fam)) {
            fontsWarned.add(fam);
            session.issue(STAGE, Issue.Severity.TODO, t, "font-" + Text.pascal(fam),
                    "The design uses the font \"" + t.fontFamily + "\"; the CSS falls back to the platform font.",
                    "Add the TTF under src/main/css and point font-family at it.");
        }
        if (t.italic) {
            return bold ? "native:ItalicBold" : light ? "native:ItalicLight" : "native:ItalicRegular";
        }
        return bold ? "native:MainBold" : light ? "native:MainLight" : "native:MainRegular";
    }

    private static void prop(StringBuilder sb, String k, String v) {
        sb.append("    ").append(k).append(": ").append(v).append(";\n");
    }
}
