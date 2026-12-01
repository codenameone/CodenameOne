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

import java.util.List;

/// Stage 2: gives every node a role -- button, text field, label, icon, card, list, toolbar --
/// with a confidence and a reason.
///
/// Names win when the designer gave them ("Sign in button", a Figma component called
/// "Input/Default"); otherwise the role is read from shape: a filled rounded box holding one
/// centred line of text is a button; a stroked box holding one grey left-aligned line is a
/// text field; three or more siblings with the same structure are a list. A role below the
/// session's confidence threshold becomes a TODO, so a person or an LLM confirms it.
final class ClassifyStage {
    static final String STAGE = "classify";
    private final ImportSession session;

    ClassifyStage(ImportSession session) {
        this.session = session;
    }

    void run(DNode root) {
        visit(root, root, 0);
        bars(root);
    }

    private void visit(DNode n, DNode root, int depth) {
        for (int i = 0; i < n.children.size(); i++) {
            visit(n.children.get(i), root, depth + 1);
        }
        if (n != root) { // NOPMD CompareObjectsWithEquals - identity
            classify(n);
        }
        lists(n);
        ImportSession.Override o = session.overrides.get(n.id);
        if (o != null && o.role != null) {
            n.role = o.role;
            n.confidence = 1;
            n.reason = "set by override";
            n.roleLocked = true;
        }
        if (o != null && o.rasterize != null) {
            n.rasterize = o.rasterize.booleanValue();
        }
        if (!n.roleLocked && n != root && n.confidence < session.confidenceThreshold) { // NOPMD CompareObjectsWithEquals
            session.issue(STAGE, Issue.Severity.TODO, n, "low-confidence-role",
                    "\"" + n.name + "\" was classified as " + Text.lower(n.role.name()) + " with "
                    + Math.round(n.confidence * 100) + "% confidence (" + n.reason + ").",
                    "Confirm or change it with designimport_set (role).");
        }
    }

    static boolean namedForItsText(DNode n) {
        if (n.text == null || n.name == null) {
            return false;
        }
        String name = Text.lower(n.name.trim());
        return name.length() > 0 && Text.lower(n.text.trim()).startsWith(name);
    }

    private static final String[] BUTTON = {"button", "btn", "cta", "action"};
    private static final String[] FIELD = {"input", "field", "textfield", "text field", "search", "textbox", "edit"};
    private static final String[] ICON = {"icon", "ic_", "ic-", "glyph", "chevron", "arrow", "close"};
    private static final String[] IMAGE = {"image", "img", "photo", "picture", "avatar", "thumbnail", "hero", "cover", "logo"};
    private static final String[] DIVIDER = {"divider", "separator", "rule", "hairline"};
    private static final String[] SWITCH = {"switch", "toggle"};
    private static final String[] RADIO = {"radio", "radiobutton", "radio button"};
    private static final String[] CHECK = {"checkbox", "check box", "tickbox", "radio", "radiobutton", "radio button"};
    private static final String[] TOOLBAR = {"toolbar", "app bar", "appbar", "navbar", "nav bar", "navigation bar", "header", "title bar"};
    private static final String[] TABS = {"tab bar", "tabbar", "bottom nav", "bottomnav", "tabs", "bottom bar"};
    private static final String[] CARD = {"card", "tile", "panel", "sheet"};
    private static final String[] LIST = {"list", "feed", "table"};

    void classify(DNode n) {
        if (n.roleLocked) {
            return;
        }
        String name = Text.lower(n.name);
        // Sketch and Figma name a text layer after what it says: "Inner box button" is a label
        // that reads so, not a layer someone named a button.
        boolean generic = Text.isGenericName(n.name) || namedForItsText(n);
        int texts = 0;
        DNode onlyText = null;
        int icons = 0;
        for (int i = 0; i < n.children.size(); i++) {
            DNode c = n.children.get(i);
            if (c.role == DNode.Role.LABEL) {
                texts++;
                onlyText = c;
            } else if (c.role == DNode.Role.ICON || c.role == DNode.Role.IMAGE) {
                icons++;
            }
        }
        // Names first.
        if (!generic) {
            // Before buttons: "RadioButton" is a radio button, not a button.
            if (Text.hasWord(name, SWITCH)) {
                set(n, DNode.Role.SWITCH, 0.9, "named \"" + n.name + "\"");
                return;
            }
            if (Text.hasWord(name, CHECK)) {
                set(n, DNode.Role.CHECKBOX, 0.9, "named \"" + n.name + "\"");
                n.radio = Text.hasWord(name, RADIO);
                return;
            }
            if (n.text == null && Text.hasWord(name, FIELD) && n.h <= 72 && !holdsControl(n)
                    && !holds(n, DNode.Role.TEXT_FIELD)) {
                set(n, DNode.Role.TEXT_FIELD, 0.9, "named \"" + n.name + "\"");
                return;
            }
            // "Buttons" holding a button and a link under it is a group of controls, not one.
            if (Text.hasWord(name, BUTTON) && n.h <= 96 && textsIn(n) <= 1) {
                set(n, DNode.Role.BUTTON, 0.9, "named \"" + n.name + "\"");
                return;
            }
            if (Text.hasWord(name, DIVIDER) && Math.min(n.w, n.h) <= 3) {
                set(n, DNode.Role.DIVIDER, 0.95, "named \"" + n.name + "\"");
                return;
            }
            // "Label + Icon" holds its caption: a picture of it would print the text twice.
            if (n.text == null && textsIn(n) == 0 && Text.hasWord(name, ICON) && n.w <= 64 && n.h <= 64) {
                set(n, DNode.Role.ICON, 0.9, "named \"" + n.name + "\"");
                n.rasterize = true;
                return;
            }
            if (n.text == null && n.children.isEmpty() && Text.hasWord(name, IMAGE)) {
                set(n, DNode.Role.IMAGE, 0.9, "named \"" + n.name + "\"");
                n.rasterize = true;
                return;
            }
            if (Text.hasWord(name, TABS) && !n.children.isEmpty()) {
                set(n, DNode.Role.TABS, 0.85, "named \"" + n.name + "\"");
                return;
            }
            if (Text.hasWord(name, TOOLBAR) && !n.children.isEmpty()) {
                set(n, DNode.Role.TOOLBAR, 0.85, "named \"" + n.name + "\"");
                return;
            }
            if (Text.hasWord(name, CARD) && !n.children.isEmpty()) {
                set(n, DNode.Role.CARD, 0.85, "named \"" + n.name + "\"");
                return;
            }
        }
        // Then geometry.
        if (n.text != null) {
            set(n, DNode.Role.LABEL, 0.95, "a text layer");
            return;
        }
        if (n.children.isEmpty()) {
            double thin = Math.min(n.w, n.h);
            double longSide = Math.max(n.w, n.h);
            if (thin <= 2.5 && longSide >= 24) {
                set(n, DNode.Role.DIVIDER, 0.9, "a hairline " + Text.num(longSide) + "px long");
                return;
            }
            // A heart or a ring is outlined too; only a rectangle is a check box's box.
            if (!n.rasterize && outlinedSquare(n)) {
                set(n, DNode.Role.CHECKBOX, 0.6, "a small outlined square");
                n.rasterize = false;
                return;
            }
            if (n.rasterize && n.w <= 48 && n.h <= 48 && ratio(n) <= 1.5) {
                set(n, DNode.Role.ICON, 0.75, "a small square picture");
                return;
            }
            if (n.rasterize) {
                set(n, DNode.Role.IMAGE, 0.85, "a picture");
                return;
            }
            if (n.w <= 40 && n.h <= 40 && ratio(n) <= 1.5) {
                n.rasterize = true;
                set(n, DNode.Role.ICON, 0.6, "a small square shape");
                return;
            }
            if (n.borderColor != null && n.w >= 140 && n.h >= 24 && n.h <= 60
                    && (n.background == null || isLight(n.background.intValue()))) {
                set(n, DNode.Role.TEXT_FIELD, 0.5, "an empty outlined box the height of an input");
                return;
            }
            if (n.background == null && n.borderColor == null) {
                set(n, DNode.Role.SPACER, 0.7, "an empty layer");
                return;
            }
            // A plain decorative shape.
            set(n, DNode.Role.CONTAINER, 0.5, "a plain shape with nothing in it");
            return;
        }
        double r = n.w / Math.max(1, n.h);
        // An outlined square beside one line: a check box with its label.
        if (n.children.size() == 2 && texts == 1 && outlinedSquare(n.children.get(0))
                && n.children.get(1).text != null && n.children.get(1).x >= n.children.get(0).right() - 1) {
            set(n, DNode.Role.CHECKBOX, 0.8, "an outlined square beside a line");
            return;
        }
        // A pill holding a knob: a switch.
        if (n.children.size() == 1 && texts == 0 && r >= 1.5 && r <= 2.4 && n.h <= 40 && n.radius >= n.h * 0.35) {
            set(n, DNode.Role.SWITCH, 0.7, "a pill with a knob");
            return;
        }
        if (texts == 0 && n.children.size() <= 1 && n.w <= 30 && n.h <= 30 && ratio(n) <= 1.2 && n.borderColor != null) {
            set(n, DNode.Role.CHECKBOX, 0.6, "a small outlined square");
            return;
        }
        if (texts == 1 && n.children.size() <= 3 && icons == n.children.size() - 1 && n.h >= 24 && n.h <= 72
                && (n.background != null || n.borderColor != null)) {
            boolean centred = Math.abs((onlyText.x + onlyText.w / 2) - (n.x + n.w / 2)) <= Math.max(3, n.w * 0.06)
                    || onlyText.textAlign == 0;
            boolean placeholderGrey = onlyText.foreground != null && isGrey(onlyText.foreground.intValue());
            boolean strongFill = n.background != null && saturation(n.background.intValue()) > 0.25 && n.backgroundAlpha > 0.5;
            boolean wide = n.w >= 140;
            if (!centred && wide && (n.borderColor != null || placeholderGrey) && !strongFill) {
                set(n, DNode.Role.TEXT_FIELD, placeholderGrey ? 0.75 : 0.6,
                        "a box holding one left-aligned " + (placeholderGrey ? "grey " : "") + "line");
                return;
            }
            if (centred || strongFill) {
                set(n, DNode.Role.BUTTON, strongFill && centred ? 0.85 : 0.65,
                        (strongFill ? "a filled box" : "a box") + " holding one " + (centred ? "centred " : "") + "line");
                return;
            }
        }
        // A tall box with one grey line at its top left: a multi-line field ("Describe your
        // experience?"), which keeps the height the design gives it.
        if (texts == 1 && n.children.size() == 1 && onlyText != null && n.h > 72 && n.w >= 140
                && (n.background != null || n.borderColor != null) && onlyText.foreground != null
                && isGrey(onlyText.foreground.intValue()) && onlyText.y - n.y <= 32 && onlyText.x - n.x <= 32
                && !(n.background != null && saturation(n.background.intValue()) > 0.25 && n.backgroundAlpha > 0.5)) {
            set(n, DNode.Role.TEXT_FIELD, 0.7, "a tall box holding one grey line at its top left");
            n.multiline = true;
            return;
        }
        if (texts == 1 && n.children.size() == 1 && n.h > 72 && n.background != null && n.backgroundAlpha > 0.5
                && saturation(n.background.intValue()) > 0.25 && onlyText != null
                && Math.abs((onlyText.x + onlyText.w / 2) - (n.x + n.w / 2)) <= Math.max(3, n.w * 0.06)
                && Math.abs((onlyText.y + onlyText.h / 2) - (n.y + n.h / 2)) <= Math.max(3, n.h * 0.06)) {
            // A layout stretched it, but a coloured box with one line dead in its centre is
            // still a button.
            set(n, DNode.Role.BUTTON, 0.6, "a filled box holding one centred line, stretched");
            return;
        }
        if (isIllustration(n, texts)) {
            // Pieces drawn over each other with no text among them: one picture, which a
            // layout of components would only take apart.
            n.rasterize = true;
            boolean small = n.w <= 48 && n.h <= 48 && ratio(n) <= 1.5;
            set(n, small ? DNode.Role.ICON : DNode.Role.IMAGE, 0.7,
                    "overlapping shapes with no text: " + (small ? "an icon" : "an illustration"));
            return;
        }
        if ((n.background != null || n.borderColor != null || n.shadow) && n.children.size() >= 2 && !n.imageBackground) {
            set(n, DNode.Role.CARD, n.shadow || n.radius > 0 ? 0.75 : 0.6, "a styled box holding several items");
            return;
        }
        set(n, DNode.Role.CONTAINER, 0.8, "a group of " + n.children.size() + " items");
    }

    /// True for a group with no text whose every leaf is a picture or a bare shape.
    static boolean onlyDrawing(DNode n) {
        if (n.text != null || n.roleLocked && n.role != DNode.Role.ICON && n.role != DNode.Role.IMAGE) {
            return false;
        }
        if (n.children.isEmpty()) {
            return n.rasterize || n.role == DNode.Role.ICON || n.role == DNode.Role.IMAGE
                    || n.role == DNode.Role.CONTAINER || n.role == DNode.Role.SPACER;
        }
        if (n.role == DNode.Role.SWITCH || n.role == DNode.Role.CHECKBOX || n.role == DNode.Role.BUTTON
                || n.role == DNode.Role.TEXT_FIELD) {
            return false;
        }
        for (int i = 0; i < n.children.size(); i++) {
            if (!onlyDrawing(n.children.get(i))) {
                return false;
            }
        }
        return true;
    }

    /// Every child a picture or a bare shape, at least two of them overlapping, and no text
    /// anywhere inside. A row of separate icons does not overlap and stays a row.
    static boolean isIllustration(DNode n, int texts) {
        if (texts > 0 || n.children.isEmpty() || n.allText().length() > 0) {
            return false;
        }
        for (int i = 0; i < n.children.size(); i++) {
            DNode c = n.children.get(i);
            boolean picture = c.role == DNode.Role.ICON || c.role == DNode.Role.IMAGE || c.rasterize;
            boolean bare = c.children.isEmpty() && (c.role == DNode.Role.CONTAINER || c.role == DNode.Role.SPACER
                    || c.role == DNode.Role.DIVIDER || c.role == DNode.Role.CHECKBOX);
            // A group that is itself only drawing (an eye inside a speech bubble) is a piece
            // of the same picture; taking it apart drew the pieces out of place.
            if (!picture && !bare && !onlyDrawing(c)) {
                return false;
            }
        }
        if (n.imageBackground) {
            // Drawn over its own picture.
            return true;
        }
        if (n.children.size() == 1) {
            // A wrapper that paints under or around its one picture (a tinted backdrop, a
            // frame) is one picture with it. A bare group around a picture is left alone:
            // flattening it gains nothing and loses the picture's own bounds.
            DNode only = n.children.get(0);
            boolean paints = n.background != null && n.backgroundAlpha > 0 || n.borderColor != null
                    || n.gradientTo != null || n.shadow;
            // ... and only when it shows: a picture filling its wrapper hides what it paints.
            paints = paints && (only.w < n.w * 0.95 || only.h < n.h * 0.95);
            return paints && (only.rasterize || only.role == DNode.Role.ICON || only.role == DNode.Role.IMAGE);
        }
        for (int i = 0; i < n.children.size(); i++) {
            DNode a = n.children.get(i);
            for (int j = i + 1; j < n.children.size(); j++) {
                DNode b = n.children.get(j);
                double ix = Math.min(a.right(), b.right()) - Math.max(a.x, b.x);
                double iy = Math.min(a.bottom(), b.bottom()) - Math.max(a.y, b.y);
                if (ix > 1 && iy > 1) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isLight(int rgb) {
        int r = (rgb >> 16) & 0xff;
        int g = (rgb >> 8) & 0xff;
        int b = rgb & 0xff;
        return r + g + b >= 600;
    }

    /// A small square with an outline and no fill: a check box's box.
    static boolean outlinedSquare(DNode n) {
        return n.children.isEmpty() && n.text == null && n.borderColor != null
                && (n.background == null || n.backgroundAlpha < 0.1) && n.w <= 30 && n.h <= 30 && n.w >= 8 && ratio(n) <= 1.2
                // A ring is a radio button's or an icon's, never a check box's square.
                && n.radius < Math.min(n.w, n.h) / 3;
    }

    /// Three or more consecutive siblings with the same shape are the items of a list.
    private void lists(DNode n) {
        List<DNode> ch = n.children;
        if (ch.size() < 3 || n.layout == DNode.Layout.GRID || n.layout == DNode.Layout.BOX_X) {
            return;
        }
        String sig = signature(ch.get(0));
        int same = 0;
        for (int i = 0; i < ch.size(); i++) {
            if (signature(ch.get(i)).equals(sig) && !ch.get(i).children.isEmpty()
                    && Math.abs(ch.get(i).h - ch.get(0).h) <= Math.max(4, ch.get(0).h * 0.3)) {
                same++;
            }
        }
        if (same >= 3 && same >= ch.size() - 1) {
            if (!n.roleLocked && (n.role == DNode.Role.CONTAINER || n.role == DNode.Role.SCREEN || n.role == DNode.Role.CARD)) {
                if (n.role != DNode.Role.SCREEN) {
                    set(n, DNode.Role.LIST, 0.75, same + " items with the same structure");
                }
            }
            for (int i = 0; i < ch.size(); i++) {
                DNode c = ch.get(i);
                if (!c.roleLocked && signature(c).equals(sig)
                        && (c.role == DNode.Role.CONTAINER || c.role == DNode.Role.CARD)) {
                    c.role = DNode.Role.LIST_ITEM;
                    c.confidence = 0.8;
                    c.reason = "one of " + same + " repeated items";
                }
            }
        }
    }

    /// The roles of a node's children in order: two list rows share it.
    static String signature(DNode d) {
        StringBuilder sb = new StringBuilder();
        sb.append(d.children.size()).append(':');
        for (int i = 0; i < d.children.size(); i++) {
            sb.append(d.children.get(i).role.ordinal()).append(',');
        }
        return sb.toString();
    }

    /// A full-width strip at the top holding a title is a toolbar; one at the bottom
    /// holding three to five evenly spaced items is a tab bar.
    private void bars(DNode scope) {
        // A screen background drawn as one box holding everything: its children are the screen's.
        DNode root = scope;
        while (root.children.size() == 1 && root.children.get(0).w >= root.w * 0.98
                && root.children.get(0).h >= root.h * 0.98 && !root.children.get(0).children.isEmpty()) {
            root = root.children.get(0);
        }
        List<DNode> ch = root.children;
        if (ch.isEmpty()) {
            return;
        }
        DNode top = ch.get(0);
        if (!top.roleLocked && top.role != DNode.Role.TOOLBAR && top.w >= root.w * 0.9 && top.y <= root.h * 0.12
                && top.h >= 40 && top.h <= Math.max(120, root.h * 0.13) && !top.children.isEmpty()
                && top.allText().length() > 0 && ch.size() > 1 && top.role != DNode.Role.LIST) {
            set(top, DNode.Role.TOOLBAR, 0.65, "a full-width strip at the top with a title");
        }
        DNode bottom = ch.get(ch.size() - 1);
        int items = bottom.children.size() == 1 ? bottom.children.get(0).children.size() : bottom.children.size();
        if (!bottom.roleLocked && bottom.role != DNode.Role.TABS && ch.size() > 1 && bottom.w >= root.w * 0.9
                && bottom.bottom() >= root.h * 0.95 && bottom.h >= 44 && bottom.h <= 120 && items >= 3 && items <= 5) {
            set(bottom, DNode.Role.TABS, 0.7, items + " items in a full-width strip at the bottom");
        }
    }

    private static void set(DNode n, DNode.Role role, double confidence, String reason) {
        n.role = role;
        n.confidence = confidence;
        n.reason = reason;
        if (role == DNode.Role.TABS || role == DNode.Role.TOOLBAR || role == DNode.Role.BUTTON
                || role == DNode.Role.TEXT_FIELD) {
            // A button whose fill is on a group inside it would otherwise lose the fill when it
            // becomes one component.
            absorbWrapper(n);
        }
    }

    private static int textsIn(DNode n) {
        int k = n.text != null && n.text.trim().length() > 0 ? 1 : 0;
        for (int i = 0; i < n.children.size(); i++) {
            k += textsIn(n.children.get(i));
        }
        return k;
    }

    /// Whether a check box, a radio button or a switch is inside: a kit's "Input" symbol
    /// reused for a payment choice is a row with a radio button, not a field to type in.
    /// Whether a descendant has the role: a field symbol holding a caption and a field of its
    /// own is a labelled field, a group, and the field inside is the field.
    static boolean holds(DNode n, DNode.Role role) {
        for (int i = 0; i < n.children.size(); i++) {
            DNode c = n.children.get(i);
            if (c.role == role || holds(c, role)) {
                return true;
            }
        }
        return false;
    }

    static boolean holdsControl(DNode n) {
        for (int i = 0; i < n.children.size(); i++) {
            DNode c = n.children.get(i);
            if (c.role == DNode.Role.CHECKBOX || c.role == DNode.Role.SWITCH || holdsControl(c)) {
                return true;
            }
        }
        return false;
    }

    /// Kits draw a bar as a group holding one background group that holds the items. The
    /// items are the bar's tabs and actions, so the bar takes the wrapper's look and its
    /// children; left alone, the whole wrapper became one tab.
    static void absorbWrapper(DNode n) {
        while (n.children.size() == 1) {
            DNode c = n.children.get(0);
            if (c.children.isEmpty() || c.rasterize || c.imageBackground || c.text != null
                    || c.w < n.w * 0.95 || c.h < n.h * 0.9) {
                return;
            }
            if (n.background == null && n.gradientTo == null) {
                n.background = c.background;
                n.backgroundAlpha = c.backgroundAlpha;
                n.gradientTo = c.gradientTo;
            }
            if (n.borderColor == null) {
                n.borderColor = c.borderColor;
                n.borderWidth = c.borderWidth;
            }
            n.radius = Math.max(n.radius, c.radius);
            n.shadow = n.shadow || c.shadow;
            // The items were arranged inside the wrapper, so its arrangement is theirs.
            n.layout = c.layout;
            n.gap = c.gap;
            n.columns = c.columns;
            n.centerCross = c.centerCross;
            for (int i = 0; i < 4; i++) {
                n.padding[i] = c.padding[i] + (i == 0 ? c.y - n.y : i == 3 ? c.x - n.x : 0);
            }
            n.children.clear();
            n.children.addAll(c.children);
        }
    }

    private static double ratio(DNode n) {
        return Math.max(n.w, n.h) / Math.max(1, Math.min(n.w, n.h));
    }

    static boolean isGrey(int rgb) {
        int r = (rgb >> 16) & 0xff;
        int g = (rgb >> 8) & 0xff;
        int b = rgb & 0xff;
        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        return max - min < 24 && max > 100 && max < 210;
    }

    static double saturation(int rgb) {
        int r = (rgb >> 16) & 0xff;
        int g = (rgb >> 8) & 0xff;
        int b = rgb & 0xff;
        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        return max == 0 ? 0 : (max - min) / (double) max;
    }
}
