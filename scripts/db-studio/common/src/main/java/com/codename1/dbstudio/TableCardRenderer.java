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
package com.codename1.dbstudio;

import com.codename1.graph.GraphNode;
import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.graph.DefaultGraphNodeRenderer;
import com.codename1.ui.graph.NodeGraph;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;

/// Draws a schema diagram's table as a card: the name over a hairline, then a row per
/// column with its key marker and its type on the right, the way a DBA tool shows one.
/// A node is a table card when its user data is `{"table", name, row...}`, each row
/// `K|name|type` with `K` being `P` (primary key), `F` (foreign key) or a space.
/// Anything else is left to the default card.
final class TableCardRenderer extends DefaultGraphNodeRenderer {
    /// World units of the title and of one column row; `Views.er` sizes nodes with them.
    static final int HEADER = 32;
    static final int ROW = 20;

    private Font cachedBase;
    private int cachedSize;
    private Font cachedFont;

    @Override
    public void paintNode(Graphics g, NodeGraph graph, GraphNode node, int x, int y, int w, int h, boolean selected) {
        Object data = node.getUserData();
        if (!(data instanceof String[]) || ((String[]) data).length < 3 || !"table".equals(((String[]) data)[0])) {
            super.paintNode(g, graph, node, x, y, w, h, selected);
            return;
        }
        String[] rows = (String[]) data;
        Style s = UIManager.getInstance().getComponentStyle("NodeGraphNode");
        int bg = s.getBgColor();
        int fg = s.getFgColor();
        int primary = UIManager.getInstance().getComponentStyle("NodeGraphNodeSelected").getFgColor();
        int accent = getAccent(node.getStyleKey(), primary);
        float zoom = graph.getZoom();
        int arc = Math.max(2, Math.round(6 * Math.min(zoom, 1.5f)));
        g.setColor(bg);
        g.fillRoundRect(x, y, w, h, arc, arc);
        int header = Math.round(HEADER * zoom);
        // The title band carries the severity: a tint of the accent, solid on the left.
        g.setColor(mix(bg, accent, 40));
        g.fillRoundRect(x, y, w, header, arc, arc);
        g.fillRect(x, y + header / 2, w, header - header / 2);
        g.setColor(accent);
        g.fillRect(x, y + arc / 2, Math.max(2, Math.round(3 * zoom)), header - arc / 2);
        g.setColor(selected ? primary : mix(bg, fg, 60));
        g.drawRoundRect(x, y, w - 1, h - 1, arc, arc);
        g.drawLine(x, y + header, x + w - 1, y + header);
        if (zoom < graph.getDetailZoom()) {
            return;
        }
        Font f = font(s.getFont(), zoom);
        g.setFont(f);
        int pad = Math.round(8 * zoom);
        g.setColor(fg);
        g.drawString(fit(node.getLabel(), f, w - pad * 2), x + pad, y + (header - f.getHeight()) / 2);
        int row = Math.round(ROW * zoom);
        int marker = f.stringWidth("FK") + pad / 2;
        for (int i = 2; i < rows.length; i++) {
            String[] parts = split(rows[i]);
            int ry = y + header + (i - 2) * row + (row - f.getHeight()) / 2;
            if (ry + f.getHeight() > y + h) {
                break;
            }
            if ("P".equals(parts[0]) || "F".equals(parts[0])) {
                g.setColor("P".equals(parts[0]) ? 0xD4A017 : primary);
                g.drawString("P".equals(parts[0]) ? "PK" : "FK", x + pad, ry);
            }
            int typeW = Math.min(f.stringWidth(parts[2]), (w - pad * 2 - marker) / 2);
            String type = fit(parts[2], f, typeW);
            g.setColor(mix(bg, fg, 140));
            g.drawString(type, x + w - pad - f.stringWidth(type), ry);
            g.setColor(fg);
            g.drawString(fit(parts[1], f, w - pad * 3 - marker - f.stringWidth(type)), x + pad + marker, ry);
        }
    }

    private static String[] split(String row) {
        int a = row.indexOf('|');
        int b = row.indexOf('|', a + 1);
        if (a < 0 || b < 0) {
            return new String[]{" ", row, ""};
        }
        return new String[]{row.substring(0, a), row.substring(a + 1, b), row.substring(b + 1)};
    }

    /// The node font at this zoom; a font that cannot be derived is used as it is.
    private Font font(Font base, float zoom) {
        if (base == null) {
            base = Font.getDefaultFont();
        }
        if (!base.isTTFNativeFont()) {
            return base;
        }
        float px = base.getPixelSize() > 0 ? base.getPixelSize() : base.getHeight();
        int size = Math.max(6, Math.round(px * Math.min(zoom, 1.5f)));
        if (base != cachedBase || size != cachedSize) {
            cachedBase = base;
            cachedSize = size;
            cachedFont = size == Math.round(px) ? base : base.derive(size, base.getStyle());
        }
        return cachedFont;
    }

    private static String fit(String text, Font f, int width) {
        if (text == null || width <= 0) {
            return "";
        }
        if (f.stringWidth(text) <= width) {
            return text;
        }
        for (int end = text.length() - 1; end > 0; end--) {
            String t = text.substring(0, end) + "...";
            if (f.stringWidth(t) <= width) {
                return t;
            }
        }
        return "";
    }

    /// `a` moved toward `b` by `amount` of 255.
    private static int mix(int a, int b, int amount) {
        int r = ((a >> 16) & 0xff) + (((b >> 16) & 0xff) - ((a >> 16) & 0xff)) * amount / 255;
        int gr = ((a >> 8) & 0xff) + (((b >> 8) & 0xff) - ((a >> 8) & 0xff)) * amount / 255;
        int bl = (a & 0xff) + ((b & 0xff) - (a & 0xff)) * amount / 255;
        return (r << 16) | (gr << 8) | bl;
    }
}
