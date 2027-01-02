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
package com.codename1.ui.table;

import com.codename1.ui.Component;
import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.plaf.Style;

/// The renderer a `DataGrid` uses for a column that has none: text aligned
/// by kind, a check box for a boolean, and an image scaled to the row.
///
/// Subclass it to change one thing, such as the colour of a value, without
/// repainting the rest.
public class DefaultGridCellRenderer implements GridCellRenderer {

    @Override
    public void paint(Graphics g, GridCell cell, int x, int y, int width, int height) {
        Object v = cell.getValue();
        Style st = cell.getStyle();
        int padL = st.getPaddingLeftNoRTL();
        int padR = st.getPaddingRightNoRTL();
        GridColumn c = cell.getColumn();
        int align = mirror(c.resolveAlignment(v), cell.getGrid() != null && cell.getGrid().isRTL());
        GridCellStyler styler = cell.isGroupRow() ? null : c.getStyler();
        int valign = -1;
        if (styler != null) {
            int own = styler.getAlignment(cell.getGrid(), cell.getRow(), c);
            if (own >= 0) {
                align = mirror(own, cell.getGrid() != null && cell.getGrid().isRTL());
            }
            valign = styler.getVerticalAlignment(cell.getGrid(), cell.getRow(), c);
        }
        if (v instanceof Image) {
            Image img = (Image) v;
            int ih = Math.max(1, height - st.getPaddingTop() - st.getPaddingBottom());
            int iw = img.getHeight() <= 0 ? ih : img.getWidth() * ih / img.getHeight();
            int ix = place(align, x + padL, width - padL - padR, iw);
            g.drawImage(img, ix, y + (height - ih) / 2, iw, ih);
            return;
        }
        if (!cell.isGroupRow() && c.resolveKind(v) == GridColumn.Kind.BOOLEAN) {
            boolean on = v instanceof Boolean && ((Boolean) v).booleanValue();
            int box = Math.min(height - 2, checkSize(cell));
            int bx = place(align, x + padL, width - padL - padR, box);
            paintCheck(g, cell, bx, top(valign, st, y, height, box), box, on);
            return;
        }
        String text = text(cell);
        if (text.length() == 0) {
            return;
        }
        if (styler != null) {
            paintStyled(g, cell, styler, text, align, valign, x, y, width, height);
            return;
        }
        Font f = font(cell);
        int avail = width - padL - padR;
        String shown = GridLook.fit(text, f, avail);
        g.setFont(f);
        g.setColor(textColor(cell, st.getFgColor()));
        int tx = place(align, x + padL, avail, f.stringWidth(shown));
        g.drawString(shown, tx, y + (height - f.getHeight()) / 2);
    }

    /// Paints text in the look its column's styler gives the cell.
    private void paintStyled(Graphics g, GridCell cell, GridCellStyler styler, String text, int align,
            int valign, int x, int y, int width, int height) {
        Style st = cell.getStyle();
        DataGrid grid = cell.getGrid();
        GridColumn c = cell.getColumn();
        int padL = st.getPaddingLeftNoRTL();
        int avail = width - padL - st.getPaddingRightNoRTL();
        int bits = styler.getTextStyle(grid, cell.getRow(), c);
        Font f = styledFont(font(cell), bits);
        g.setFont(f);
        g.setColor(shownTextColor(cell));
        int lineH = Math.max(1, f.getHeight());
        String[] lines;
        if ((bits & GridCellStyler.WRAP) != 0) {
            // text at the top or the bottom starts at the padding there, which leaves less room
            int room = height - (valign == Component.TOP ? st.getPaddingTop()
                    : valign == Component.BOTTOM ? st.getPaddingBottom() : 0);
            lines = wrap(text, f, avail, Math.max(1, room / lineH));
        } else {
            lines = new String[] {GridLook.fit(text, f, avail)};
        }
        int total = lines.length * lineH;
        int ty = top(valign, st, y, height, total);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            int lw = f.stringWidth(line);
            int tx = place(align, x + padL, avail, lw);
            int ly = ty + i * lineH;
            g.drawString(line, tx, ly);
            if ((bits & GridCellStyler.UNDERLINE) != 0) {
                int uy = ly + f.getAscent() + 1;
                g.drawLine(tx, uy, tx + lw, uy);
            }
            if ((bits & GridCellStyler.STRIKETHROUGH) != 0) {
                int sy = ly + f.getAscent() * 2 / 3;
                g.drawLine(tx, sy, tx + lw, sy);
            }
        }
    }

    // Where content of a height starts in a cell: at the top or bottom padding, or centered.
    private static int top(int valign, Style st, int y, int height, int content) {
        if (valign == Component.TOP) {
            return y + st.getPaddingTop();
        }
        if (valign == Component.BOTTOM) {
            return y + height - st.getPaddingBottom() - content;
        }
        return y + (height - content) / 2;
    }

    // The side of a check box, which grows with the grid's zoom as text does.
    private static int checkSize(GridCell cell) {
        return GridLook.mm(cell.getGrid() == null ? 3.4f : 3.4f * (float) cell.getGrid().getZoom());
    }

    /// The lines `text` breaks into at spaces to fit `width`, at most `max` of them.
    static String[] wrap(String text, Font f, int width, int max) {
        java.util.ArrayList<String> out = new java.util.ArrayList<String>();
        int n = text.length();
        int start = 0;
        while (start < n && out.size() < max) {
            int end = start;
            int lastBreak = -1;
            while (end < n && text.charAt(end) != '\n' && f.substringWidth(text, start, end - start + 1) <= width) {
                if (text.charAt(end) == ' ') {
                    lastBreak = end;
                }
                end++;
            }
            if (end < n && text.charAt(end) != '\n' && lastBreak > start) {
                end = lastBreak;
            } else if (end == start && end < n && text.charAt(end) != '\n') {
                end = start + 1;
            }
            out.add(text.substring(start, end));
            start = end;
            // the spaces a line was broken at go with the break; a line break of the text's
            // own ends one line, so two of them leave an empty one
            while (start < n && text.charAt(start) == ' ') {
                start++;
            }
            if (start < n && text.charAt(start) == '\n') {
                start++;
            }
        }
        if (out.isEmpty()) {
            out.add("");
        }
        return out.toArray(new String[out.size()]);
    }

    /// `f` in bold, italic or both as `bits` asks; `f` itself when it asks neither.
    protected static Font styledFont(Font f, int bits) {
        int style = ((bits & GridCellStyler.BOLD) != 0 ? Font.STYLE_BOLD : 0)
                | ((bits & GridCellStyler.ITALIC) != 0 ? Font.STYLE_ITALIC : 0);
        if (style == 0) {
            return f;
        }
        if (f.isTTFNativeFont()) {
            float px = f.getPixelSize();
            return f.deriveNativeFace(px > 0 ? px : f.getHeight(), style);
        }
        return Font.createSystemFont(f.getFace(), style, f.getSize());
    }

    @Override
    public int getPreferredWidth(GridCell cell) {
        Object v = cell.getValue();
        Style st = cell.getStyle();
        int pad = st.getPaddingLeftNoRTL() + st.getPaddingRightNoRTL();
        if (v instanceof Image) {
            return pad + GridLook.mm(6);
        }
        if (cell.getColumn().resolveKind(v) == GridColumn.Kind.BOOLEAN) {
            return pad + checkSize(cell);
        }
        Font f = font(cell);
        GridCellStyler styler = cell.isGroupRow() ? null : cell.getColumn().getStyler();
        if (styler != null && cell.getGrid() != null) {
            f = styledFont(f, styler.getTextStyle(cell.getGrid(), cell.getRow(), cell.getColumn()));
        }
        return pad + f.stringWidth(text(cell));
    }

    /// The text a cell shows; by default its column's format of the value.
    protected String text(GridCell cell) {
        return cell.getColumn().format(cell.getValue());
    }

    /// The colour a cell's text is painted in, selected or not: what its column's styler gives it
    /// where that reads on what is behind it, and the row style's otherwise.
    protected final int shownTextColor(GridCell cell) {
        DataGrid grid = cell.getGrid();
        GridColumn c = cell.getColumn();
        GridCellStyler styler = c == null ? null : c.getStyler();
        int color = styler == null ? -1 : styler.getTextColor(grid, cell.getRow(), c);
        if (styler != null && cell.shownSelected) {
            int fill = styler.getFillColor(grid, cell.getRow(), c);
            if (fill < 0) {
                color = -1;
            } else if (color < 0) {
                // a filled cell keeps its fill under the selection's wash, so its text
                // reads against that, not against the selection colour
                color = textOverSelectedFill(fill);
            }
        }
        return color >= 0 ? color : textColor(cell, cell.getStyle().getFgColor());
    }

    /// The colour of a cell's text, given the row style's.
    protected int textColor(GridCell cell, int defaultColor) {
        return defaultColor;
    }

    /// The font of a cell's text; by default the row style's.
    protected Font font(GridCell cell) {
        return cell.getStyle().getFont();
    }

    /// Paints a check box of side `size` at `x`, `y`.
    protected void paintCheck(Graphics g, GridCell cell, int x, int y, int size, boolean on) {
        Style check = GridLook.style("DataGridCheck");
        int arc = Math.max(2, size / 4);
        int a = g.getAlpha();
        if (!cell.isEditable()) {
            g.setAlpha(a * 3 / 5);
        }
        if (on) {
            g.setColor(check.getBgColor());
            g.fillRoundRect(x, y, size, size, arc, arc);
            g.setColor(check.getFgColor());
            int s = size;
            // The tick, two strokes a pixel apart so it reads at any density.
            for (int d = 0; d < Math.max(1, s / 10); d++) {
                g.drawLine(x + s / 4, y + s / 2 + d, x + s * 5 / 12, y + s * 7 / 10 + d);
                g.drawLine(x + s * 5 / 12, y + s * 7 / 10 + d, x + s * 3 / 4, y + s * 3 / 10 + d);
            }
        } else {
            g.setColor(GridLook.mix(GridLook.under(cell.getStyle()), cell.getStyle().getFgColor(), 150));
            g.drawRoundRect(x, y, size - 1, size - 1, arc, arc);
        }
        g.setAlpha(a);
    }

    /// `align` as it reads in the grid's direction: right to left, LEFT is
    /// the right edge and RIGHT the left one, so text starts and numbers end
    /// where the language puts them.
    protected static int mirror(int align, boolean rtl) {
        if (!rtl) {
            return align;
        }
        if (align == Component.LEFT) {
            return Component.RIGHT;
        }
        return align == Component.RIGHT ? Component.LEFT : align;
    }

    /// Where something `w` wide starts in a span from `x`, `avail` wide.
    protected static int place(int align, int x, int avail, int w) {
        if (align == Component.RIGHT) {
            return x + avail - w;
        }
        if (align == Component.CENTER) {
            return x + (avail - w) / 2;
        }
        return x;
    }

    /// The text colour that reads on a filled cell under the selection's wash.
    static int textOverSelectedFill(int fill) {
        int under = GridLook.mix(fill, GridLook.selected("DataGridRow").getBgColor(), DataGrid.SELECTED_FILL_TINT);
        return luma(under) > 140 ? 0x1a1a1a : 0xf2f2f2;
    }

    /// The rough brightness of an RGB colour, 0 to 255.
    private static int luma(int rgb) {
        return (((rgb >> 16) & 0xff) * 299 + ((rgb >> 8) & 0xff) * 587 + (rgb & 0xff) * 114) / 1000;
    }
}
