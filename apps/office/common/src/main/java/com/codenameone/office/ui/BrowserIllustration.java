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
package com.codenameone.office.ui;

import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Font;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.geom.Dimension;

/// A drawing of the browser window the person has to click in, with numbered rings on
/// exactly the places to click: Safari's Settings, Extensions, with Quantum Office's box
/// ticked; or Firefox's `about:debugging` page with its Load Temporary Add-on button. The
/// rings pulse so the eye finds them. It is a picture of the browser, so it keeps the
/// browser's own light colours in a dark app.
final class BrowserIllustration extends Component {
    static final int SAFARI = 0;
    static final int FIREFOX = 1;

    private static final int WINDOW = 0xf6f6f6;
    private static final int BAR = 0xe4e4e4;
    private static final int LINE = 0xc9c9c9;
    private static final int INK = 0x1d1d1f;
    private static final int MUTED = 0x6e6e73;
    private static final int BLUE = 0x0a84ff;
    private static final int RING = 0xff6a00;

    // the drawing's own size in millimetres at full scale; narrower, it scales down whole
    static final float WIDE = 100;
    static final float HIGH = 46;

    private final int kind;
    private final long start = System.currentTimeMillis();
    // the scale the last paint used: 1 at WIDE millimetres or more
    private float scale = 1;
    // where the last paint put each numbered ring, badge and pulse included, relative to
    // this component: x, y, width, height
    private final java.util.List<int[]> markers = new java.util.ArrayList<int[]>();

    BrowserIllustration(int kind) {
        this.kind = kind;
        setName(kind == SAFARI ? "Connect-safari-picture" : "Connect-firefox-picture");
        getAllStyles().setBgTransparency(0);
        getAllStyles().setMarginUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        getAllStyles().setMargin(1, 1, 0, 0);
    }

    @Override
    protected void initComponent() {
        super.initComponent();
        Form f = getComponentForm();
        if (f != null) {
            f.registerAnimated(this);
        }
    }

    @Override
    protected void deinitialize() {
        Form f = getComponentForm();
        if (f != null) {
            f.deregisterAnimated(this);
        }
        super.deinitialize();
    }

    @Override
    public boolean animate() {
        return true;
    }

    // the most height the picture may take, 0 for no limit
    private int maxHeight;

    // the drawing's scale at a width: whole at WIDE millimetres, smaller below, and smaller
    // again when its height is limited
    private float scaleAt(int width) {
        int full = Display.getInstance().convertToPixels(WIDE);
        float s = width <= 0 || width >= full ? 1f : width / (float) full;
        if (maxHeight > 0) {
            s = Math.min(s, maxHeight / (float) Display.getInstance().convertToPixels(HIGH));
        }
        return Math.max(s, 0.3f);
    }

    /// Limits the picture's height; it scales down whole to fit.
    ///
    /// #### Parameters
    ///
    /// - `px`: the most height, in pixels
    ///
    /// #### Returns
    ///
    /// true when this changed the picture's size
    boolean limitHeight(int px) {
        int full = Display.getInstance().convertToPixels(HIGH);
        int limit = px >= full ? 0 : Math.max(1, px);
        if (limit == maxHeight) {
            return false;
        }
        maxHeight = limit;
        setShouldCalcPreferredSize(true);
        return true;
    }

    /// As wide as the drawing, and as tall as it is at the width it was given: the picture
    /// keeps its proportions, so on a narrow screen it is shorter rather than cut.
    @Override
    protected Dimension calcPreferredSize() {
        Display d = Display.getInstance();
        int avail = getWidth() - getStyle().getHorizontalPadding();
        float s = scaleAt(avail);
        return new Dimension(d.convertToPixels(WIDE), (int) Math.floor(d.convertToPixels(HIGH) * s));
    }

    /// The numbered rings of the last paint, each as x, y, width and height relative to the
    /// component, with its number's badge and the widest pulse included.
    ///
    /// #### Returns
    ///
    /// the rings, in step order
    java.util.List<int[]> markers() {
        return new java.util.ArrayList<int[]>(markers);
    }

    private Font font(boolean bold, float mm) {
        if (!Font.isTrueTypeFileSupported()) {
            return Font.getDefaultFont();
        }
        return Font.createTrueTypeFont(bold ? Font.NATIVE_MAIN_BOLD : Font.NATIVE_MAIN_REGULAR, mm * scale);
    }

    private int mm(float v) {
        return Display.getInstance().convertToPixels(v * scale);
    }

    private static void text(Graphics g, String s, int x, int y, Font f, int color) {
        g.setFont(f);
        g.setColor(color);
        g.drawString(s, x, y);
    }

    // a pulsing ring with its step number, around the rectangle to click
    private void ring(Graphics g, int x, int y, int w, int h, String n) {
        float phase = ((System.currentTimeMillis() - start) % 1400) / 1400f;
        int grow = (int) (mm(1.2f) * phase);
        int pad = mm(0.8f);
        int most = pad + mm(1.2f) + 1;
        int dd = mm(4.2f);
        int right = Math.max(x + w + most, x + w + pad + dd - dd / 2);
        int topEdge = Math.min(y - most, y - pad - dd / 2);
        markers.add(new int[] {x - most - getX(), topEdge - getY(), right - (x - most), y + h + most - topEdge});
        g.setColor(RING);
        g.setAlpha((int) (255 * (1f - phase)));
        g.drawRoundRect(x - pad - grow, y - pad - grow, w + 2 * (pad + grow), h + 2 * (pad + grow), mm(2), mm(2));
        g.setAlpha(255);
        for (int i = 0; i < 2; i++) {
            g.drawRoundRect(x - pad + i, y - pad + i, w + 2 * (pad - i), h + 2 * (pad - i), mm(2), mm(2));
        }
        int d = mm(4.2f);
        int bx = x + w + pad - d / 2;
        int by = y - pad - d / 2;
        g.fillArc(bx, by, d, d, 0, 360);
        Font f = font(true, 2.6f);
        text(g, n, bx + (d - f.stringWidth(n)) / 2, by + (d - f.getHeight()) / 2, f, 0xffffff);
    }

    private void window(Graphics g, int x, int y, int w, int h, String title) {
        int r = mm(2.4f);
        g.setColor(0x000000);
        g.setAlpha(40);
        g.fillRoundRect(x + mm(0.4f), y + mm(0.8f), w, h, r, r);
        g.setAlpha(255);
        g.setColor(WINDOW);
        g.fillRoundRect(x, y, w, h, r, r);
        g.setColor(LINE);
        g.drawRoundRect(x, y, w - 1, h - 1, r, r);
        int[] dots = {0xff5f57, 0xfebc2e, 0x28c840};
        int d = mm(2.4f);
        for (int i = 0; i < 3; i++) {
            g.setColor(dots[i]);
            g.fillArc(x + mm(2.5f) + i * (d + mm(1.4f)), y + mm(2.2f), d, d, 0, 360);
        }
        Font f = font(true, 2.7f);
        text(g, title, x + (w - f.stringWidth(title)) / 2, y + mm(1.8f), f, INK);
    }

    @Override
    public void paint(Graphics g) {
        g.setAntiAliased(true);
        g.setAntiAliasedText(true);
        markers.clear();
        scale = scaleAt(getWidth() - getStyle().getHorizontalPadding());
        int w = Math.min(getWidth(), mm(WIDE));
        int x = getX() + (getWidth() - w) / 2;
        int y = getY() + mm(2);
        int h = Math.min(getHeight(), mm(HIGH)) - mm(4);
        if (kind == SAFARI) {
            paintSafari(g, x, y, w, h);
        } else {
            paintFirefox(g, x, y, w, h);
        }
    }

    // Safari, Settings, Extensions: the tab, then Quantum Office's box
    private void paintSafari(Graphics g, int x, int y, int w, int h) {
        window(g, x, y, w, h, "Extensions");
        String[] tabs = {"General", "Tabs", "Privacy", "Websites", "Extensions", "Advanced"};
        Font tf = font(false, 2.3f);
        int cell = (w - mm(6)) / tabs.length;
        int ty = y + mm(7);
        int extX = 0;
        for (int i = 0; i < tabs.length; i++) {
            int cx = x + mm(3) + i * cell;
            boolean sel = i == 4;
            if (sel) {
                g.setColor(BAR);
                g.fillRoundRect(cx + mm(0.5f), ty, cell - mm(1), mm(8.5f), mm(1.5f), mm(1.5f));
                extX = cx + mm(0.5f);
            }
            g.setColor(sel ? BLUE : MUTED);
            int icon = mm(3.4f);
            g.fillRoundRect(cx + (cell - icon) / 2, ty + mm(0.8f), icon, icon, mm(1), mm(1));
            text(g, tabs[i], cx + (cell - tf.stringWidth(tabs[i])) / 2, ty + mm(4.6f), tf, sel ? BLUE : INK);
        }
        int top = ty + mm(10.5f);
        g.setColor(LINE);
        g.drawLine(x, top - mm(1), x + w - 1, top - mm(1));
        // the list of extensions, and Quantum Office's row
        int lw = (int) (w * 0.42f);
        g.setColor(0xffffff);
        g.fillRect(x + mm(3), top + mm(1), lw, y + h - top - mm(4));
        g.setColor(LINE);
        g.drawRect(x + mm(3), top + mm(1), lw, y + h - top - mm(4));
        int row = mm(6.5f);
        int ry = top + mm(2);
        g.setColor(0xdcebff);
        g.fillRect(x + mm(3) + 1, ry, lw - 1, row);
        int box = mm(3.2f);
        int bx = x + mm(5);
        int by = ry + (row - box) / 2;
        g.setColor(BLUE);
        g.fillRoundRect(bx, by, box, box, mm(0.8f), mm(0.8f));
        g.setColor(0xffffff);
        g.drawLine(bx + box / 5, by + box / 2, bx + box * 2 / 5, by + box * 3 / 4);
        g.drawLine(bx + box * 2 / 5, by + box * 3 / 4, bx + box * 4 / 5, by + box / 4);
        Font rf = font(false, 2.6f);
        text(g, "Quantum Office", bx + box + mm(2), ry + (row - rf.getHeight()) / 2, rf, INK);
        g.setColor(LINE);
        g.drawRoundRect(bx, ry + row + (row - box) / 2, box, box, mm(0.8f), mm(0.8f));
        text(g, "Other extension", bx + box + mm(2), ry + row + (row - rf.getHeight()) / 2, rf, MUTED);
        // Quantum Office's page: what it may read, and where Safari asks to allow it
        int px = x + mm(3) + lw + mm(4);
        Font bf = font(true, 3f);
        text(g, "Quantum Office", px, top + mm(2), bf, INK);
        Font sf = font(false, 2.3f);
        text(g, "Can read drive.google.com and", px, top + mm(7), sf, MUTED);
        text(g, "clients6.google.com", px, top + mm(10.5f), sf, MUTED);
        int ebw = sf.stringWidth("Edit Websites...") + mm(4);
        g.setColor(0xffffff);
        g.fillRoundRect(px, top + mm(16), ebw, mm(5.5f), mm(1.2f), mm(1.2f));
        g.setColor(LINE);
        g.drawRoundRect(px, top + mm(16), ebw, mm(5.5f), mm(1.2f), mm(1.2f));
        text(g, "Edit Websites...", px + mm(2), top + mm(16) + (mm(5.5f) - sf.getHeight()) / 2, sf, INK);
        ring(g, extX, ty, cell - mm(1), mm(8.5f), "1");
        ring(g, bx - mm(0.6f), by - mm(0.6f), box + mm(1.2f) + rf.stringWidth("Quantum Office") + mm(2), box + mm(1.2f), "2");
        ring(g, px, top + mm(16), ebw, mm(5.5f), "3");
    }

    // Firefox, about:debugging, This Firefox: Load Temporary Add-on
    private void paintFirefox(Graphics g, int x, int y, int w, int h) {
        window(g, x, y, w, h, "");
        // the tab and the address bar
        Font f = font(false, 2.4f);
        int tabW = mm(34);
        g.setColor(0xffffff);
        g.fillRoundRect(x + mm(14), y + mm(1.2f), tabW, mm(4.6f), mm(1.2f), mm(1.2f));
        text(g, "Debugging - Runtime", x + mm(16), y + mm(1.2f) + (mm(4.6f) - f.getHeight()) / 2, f, INK);
        int ay = y + mm(7.2f);
        int aw = w - mm(6);
        g.setColor(0xffffff);
        g.fillRoundRect(x + mm(3), ay, aw, mm(5.4f), mm(2.4f), mm(2.4f));
        g.setColor(LINE);
        g.drawRoundRect(x + mm(3), ay, aw, mm(5.4f), mm(2.4f), mm(2.4f));
        String addr = "about:debugging#/runtime/this-firefox";
        text(g, addr, x + mm(6), ay + (mm(5.4f) - f.getHeight()) / 2, f, INK);
        int top = ay + mm(7.5f);
        g.setColor(LINE);
        g.drawLine(x, top - mm(1), x + w - 1, top - mm(1));
        // the sidebar, with This Firefox chosen
        int sw = (int) (w * 0.28f);
        g.setColor(0xededf0);
        g.fillRect(x + 1, top, sw, y + h - top - mm(1.5f));
        g.setColor(0xdcebff);
        g.fillRect(x + 1, top + mm(3), sw, mm(6));
        Font sf = font(true, 2.5f);
        text(g, "This Firefox", x + mm(3), top + mm(3) + (mm(6) - sf.getHeight()) / 2, sf, BLUE);
        text(g, "Setup", x + mm(3), top + mm(11), font(false, 2.4f), MUTED);
        // the page: Temporary Extensions and its button
        int px = x + sw + mm(4);
        Font hf = font(true, 3f);
        text(g, "Temporary Extensions", px, top + mm(3), hf, INK);
        String label = "Load Temporary Add-on...";
        int bw = f.stringWidth(label) + mm(5);
        int by = top + mm(10);
        g.setColor(0xe0e0e6);
        g.fillRoundRect(px, by, bw, mm(6), mm(1.2f), mm(1.2f));
        text(g, label, px + mm(2.5f), by + (mm(6) - f.getHeight()) / 2, f, INK);
        text(g, "Then choose quantum-office-firefox.xpi", px, by + mm(9), font(false, 2.3f), MUTED);
        ring(g, x + mm(3), ay, Math.min(aw, f.stringWidth(addr) + mm(6)), mm(5.4f), "1");
        ring(g, px, by, bw, mm(6), "2");
    }
}
