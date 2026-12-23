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
package com.codename1.tools.uimodel;

import java.util.ArrayList;
import java.util.List;

/// One component of a captured screen, as `DumpForm` and the simulator write it.
final class Node {
    String type = "";
    String cls = "";
    String uiid = "";
    String name = "";
    String text = "";
    String layout = "";
    String scroll = "";
    String border = "";
    String bg = "";
    String fg = "";
    String font = "";
    String padding = "";
    String margin = "";
    String align = "";
    String opacity = "";
    String decoration = "";
    String state = "";
    String icon = "";
    /// Checksums of what the border and the background image draw. A capture made on an older
    /// tool has neither, and then neither is compared.
    boolean drawn;
    String drawing = "";
    String image = "";
    /// What it is set to, where that is neither words nor a picture: a switch, a slider's
    /// progress, or that it is not shown (invisible or hidden).
    String value = "";
    /// The class that draws it, empty when that is a painter of the application's, and null in a
    /// capture made on an older tool.
    String by;
    /// What an empty field shows instead of its text.
    String hint = "";
    /// `text` without the date and time it was captured at, and `hint`. Set by `FormModel`.
    String steady = "";
    String steadyHint = "";
    /// The words in it and in all it holds, as `FormDiff` pairs by: as they are, and without the
    /// time. Null until asked for.
    final String[] words = new String[2];
    int x;
    int y;
    int w;
    int h;
    boolean ignored;
    Node parent;
    final List<Node> children = new ArrayList<Node>();
    /// Identifies the component within its screen in a later capture too: its name, or its
    /// type, UIID and words, under its parent's key. Set by `FormModel`.
    String key = "";

    int relX() {
        return parent == null ? x : x - parent.x;
    }

    int relY() {
        return parent == null ? y : y - parent.y;
    }

    int[] bounds() {
        return new int[]{x, y, w, h};
    }

    /// What a person would call it: `Button "Pay now"`, `Container #cart`, `Label [Title]`.
    /// The style is named when it is not the one its type implies: it is what a stylesheet
    /// rule is called, and nothing else on the line says which one to edit.
    String describe() {
        String style = uiid.length() == 0 || uiid.equals(type) ? "" : " [" + uiid + "]";
        if (name.length() > 0) {
            return type + " #" + name + style;
        }
        return type + (text.length() > 0 ? " \"" + shorten(text) + "\"" : "") + style;
    }

    static String shorten(String s) {
        return s.length() > 40 ? s.substring(0, 37) + "..." : s;
    }

    boolean isInvisible() {
        return value.startsWith("invisible") || parent != null && parent.isInvisible();
    }

    /// Whether anything of its own can be on the screen: a container without a background
    /// only holds others.
    boolean draws() {
        return !isInvisible() && w > 0 && h > 0 && (children.isEmpty() || !"none".equals(bg) || !isPlain());
    }

    /// Whether it draws one colour and nothing else behind what it holds.
    boolean isPlain() {
        return drawing.length() == 0 && image.length() == 0 && ("none".equals(border) || "empty".equals(border)
                || border.length() == 0) && ("255".equals(opacity) || opacity.length() == 0);
    }

    /// Whether that colour hides everything under it.
    boolean isSolid() {
        return !"none".equals(bg) && bg.indexOf('/') < 0;
    }

    /// The colour that comes of its background drawn over `rgb`.
    int over(int rgb) {
        if ("none".equals(bg)) {
            return rgb;
        }
        String[] f = bg.split("/");
        int own;
        try {
            own = Integer.parseInt(f[0], 16);
        } catch (NumberFormatException unknown) {
            return rgb;
        }
        int alpha = f.length > 1 ? FormModel.number(f[1]) : 255;
        int out = 0;
        for (int shift = 0; shift < 24; shift += 8) {
            int v = ((own >> shift & 0xff) * alpha + (rgb >> shift & 0xff) * (255 - alpha) + 127) / 255;
            out |= v << shift;
        }
        return out;
    }

    /// Whether `other` is this node or inside it.
    boolean contains(Node other) {
        for (Node n = other; n != null; n = n.parent) {
            if (n == this) {
                return true;
            }
        }
        return false;
    }

    /// What a capture says about the component, as pairs of a property and its value. The
    /// properties have the names `FormDiff` gives them.
    String[][] properties() {
        return new String[][]{{"type", type}, {"class", cls}, {"uiid", uiid}, {"name", name}, {"layout", layout},
                {"scroll", scroll}, {"border", border + " " + drawing}, {"bg-image", image}, {"bg", bg}, {"fg", fg},
                {"font", font}, {"padding", padding}, {"margin", margin}, {"align", align}, {"opacity", opacity},
                {"decoration", decoration}, {"state", state}, {"icon", icon}, {"value", value},
                {"hint", hint}};
    }

    int size() {
        int n = 1;
        for (Node c : children) {
            n += c.size();
        }
        return n;
    }
}
