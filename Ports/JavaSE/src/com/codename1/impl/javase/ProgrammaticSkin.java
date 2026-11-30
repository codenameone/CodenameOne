/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Codename One in the LICENSE file that accompanied this code.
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
 * Please contact Codename One through http://www.codenameone.com/ if
 * you need additional information or have any questions.
 */
package com.codename1.impl.javase;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;

/// A device skin drawn on the fly from the curated device table
/// (`SimulatorDeviceCatalogData`), the way the Skin Designer draws one.
///
/// The output is the same `.skin` archive a file on disk holds -- skin and
/// map images, `skin.properties`, the platform's theme -- built in memory and
/// handed to the loader that reads every other skin. Going through the one
/// loader is the point: a second path that set the simulator's fields itself
/// would have to repeat every reset the loader does, and the first one it
/// missed would leak the previous device's safe area into this one.
///
/// The geometry mirrors `tools/foldable-skins/GenerateFoldableSkins`, which
/// draws the bundled iPhone Duo: equal bezel on every side, concentric
/// corners, `roundScreen=true` so the frame is painted over the UI and its
/// rounded corners mask the app like glass. Screen sizes and densities are
/// the device's real pixels; cutouts and safe insets come from its points
/// times its scale.
final class ProgrammaticSkin {
    /// The prefix of a programmatic skin in the "skin" preference.
    static final String PREFIX = "prog:";

    static final String CATEGORY_PHONE = "phone";
    static final String CATEGORY_FOLDABLE = "foldable";
    static final String CATEGORY_TABLET = "tablet";
    static final String CATEGORY_WATCH = "watch";

    /// Watches are not in the skin designer's database, so their rows are
    /// written here, in the same columns. Apple Watch sizes are LOGICAL
    /// POINTS, which is what the watch host reports as the display size
    /// (scaleValue is 1 on the watch slice); the Wear sizes are pixels. The
    /// cutout column carries the face shape: "round" or "rect".
    static final String[][] WATCH_ROWS = {
        {"apple_watch_45mm", CATEGORY_WATCH, "Apple Watch 45mm", "ios", "198", "242", "163", "1.0", "rect", "0", "0", "", "", "0", "0", "0"},
        {"apple_watch_41mm", CATEGORY_WATCH, "Apple Watch 41mm", "ios", "176", "215", "163", "1.0", "rect", "0", "0", "", "", "0", "0", "0"},
        {"wear_os_round", CATEGORY_WATCH, "Wear OS Round", "and", "454", "454", "326", "1.0", "round", "0", "0", "", "", "0", "0", "0"},
        {"wear_os_square", CATEGORY_WATCH, "Wear OS Square", "and", "400", "400", "326", "1.0", "rect", "0", "0", "", "", "0", "0", "0"},
    };

    /// Corner radius of a non-circular watch display, as a fraction of its
    /// short edge. CN1WatchHost derives the device's safe area from the same
    /// ratio, so the simulator and the watch agree about where the curve is.
    static final double WATCH_CORNER_RADIUS_RATIO = 0.0707;

    final String id;
    final String category;
    final String label;
    final String platform;
    final int width;
    final int height;
    final int ppi;
    final double scale;
    final String cutout;
    final int safeTopPt;
    final int safeBottomPt;
    final String foldOrientation;
    final int coverWidth;
    final int coverHeight;
    final int coverPpi;

    private ProgrammaticSkin(String[] r) {
        id = r[0];
        category = r[1];
        label = r[2];
        platform = r[3];
        width = Integer.parseInt(r[4]);
        height = Integer.parseInt(r[5]);
        ppi = Integer.parseInt(r[6]);
        scale = Double.parseDouble(r[7]);
        cutout = r[8];
        safeTopPt = Integer.parseInt(r[9]);
        safeBottomPt = Integer.parseInt(r[10]);
        foldOrientation = r[12];
        coverWidth = Integer.parseInt(r[13]);
        coverHeight = Integer.parseInt(r[14]);
        coverPpi = Integer.parseInt(r[15]);
    }

    private static List<ProgrammaticSkin> all;

    /// Every curated device, in menu order.
    static synchronized List<ProgrammaticSkin> all() {
        if (all == null) {
            List<ProgrammaticSkin> l = new ArrayList<ProgrammaticSkin>();
            for (String[] r : SimulatorDeviceCatalogData.ROWS) {
                l.add(new ProgrammaticSkin(r));
            }
            for (String[] r : WATCH_ROWS) {
                l.add(new ProgrammaticSkin(r));
            }
            all = Collections.unmodifiableList(l);
        }
        return all;
    }

    /// The device for a `prog:<id>` preference value or a bare id, or null.
    static ProgrammaticSkin find(String idOrPref) {
        if (idOrPref == null) {
            return null;
        }
        String key = idOrPref.startsWith(PREFIX) ? idOrPref.substring(PREFIX.length()) : idOrPref;
        for (ProgrammaticSkin s : all()) {
            if (s.id.equals(key)) {
                return s;
            }
        }
        return null;
    }

    static boolean isProgrammatic(String pref) {
        return pref != null && pref.startsWith(PREFIX);
    }

    String prefValue() {
        return PREFIX + id;
    }

    boolean isFoldable() {
        return foldOrientation != null && foldOrientation.length() > 0 && coverWidth > 0 && coverHeight > 0;
    }

    boolean isTablet() {
        return CATEGORY_TABLET.equals(category);
    }

    boolean isWatch() {
        return CATEGORY_WATCH.equals(category);
    }

    boolean isRoundWatch() {
        return isWatch() && "round".equals(cutout);
    }

    static int watchCornerRadius(int dw, int dh) {
        return (int) Math.round(WATCH_CORNER_RADIUS_RATIO * Math.min(dw, dh));
    }

    boolean isIOS() {
        return "ios".equals(platform);
    }

    int bezel() {
        return Math.max(24, Math.round(Math.min(width, height) * (isTablet() ? 0.045f : 0.04f)));
    }

    /// The display's corner radius in pixels. A phone with no cutout and a
    /// 20 point status bar is a home-button phone with square glass.
    int screenRadius() {
        if (hasHomeButton()) {
            return 0;
        }
        return Math.round(Math.min(width, height) * (isTablet() ? 0.035f : 0.11f));
    }

    boolean hasHomeButton() {
        return !isFoldable() && "none".equals(cutout) && safeTopPt <= 20 && safeBottomPt == 0 && isIOS();
    }

    int px(int pt) {
        return (int) Math.round(pt * scale);
    }

    /// The portrait cutout in screen pixels, or null.
    Rectangle cutoutRect(int screenW) {
        if ("island".equals(cutout)) {
            int w = px(126);
            int h = px(37);
            return new Rectangle((screenW - w) / 2, px(11), w, h);
        }
        if ("notch".equals(cutout)) {
            int w = px(209);
            int h = px(30);
            return new Rectangle((screenW - w) / 2, 0, w, h);
        }
        if ("hole".equals(cutout)) {
            int d = Math.max(px(10), 24);
            return new Rectangle((screenW - d) / 2, px(12), d, d);
        }
        return null;
    }

    /// The `.skin` archive for this device.
    ///
    /// @param theme the platform's native theme `.res`, embedded so the
    /// "Embedded" theme choice has something to use; may be null
    byte[] toSkinArchive(byte[] theme) throws IOException {
        if (isWatch()) {
            return watchArchive(theme);
        }
        int b = bezel();
        int sw = width;
        int sh = height;
        int w = sw + b * 2;
        int h = sh + b * 2;
        int sr = screenRadius();
        int bodyR = sr + b;
        int topBand = 0;
        int bottomBand = 0;
        if (hasHomeButton()) {
            // Forehead and chin for the earpiece and the button.
            topBand = Math.round(sh * 0.11f);
            bottomBand = topBand;
            h += topBand + bottomBand;
            bodyR = Math.round(w * 0.14f);
        }
        Rectangle screen = new Rectangle(b, b + topBand, sw, sh);

        BufferedImage skin = body(w, h, bodyR);
        Graphics2D g = gfx(skin);
        screenRecess(g, screen, sr);
        Rectangle cut = cutoutRect(sw);
        if (cut != null) {
            g.setColor(new Color(0x050506));
            int arc = Math.min(cut.width, cut.height);
            if ("notch".equals(cutout)) {
                g.fillRoundRect(screen.x + cut.x, screen.y + cut.y - arc, cut.width, cut.height + arc, arc, arc);
            } else {
                g.fillRoundRect(screen.x + cut.x, screen.y + cut.y, cut.width, cut.height, arc, arc);
            }
        }
        if (hasHomeButton()) {
            int d = Math.round(topBand * 0.62f);
            g.setColor(new Color(0x2c2c2e));
            g.fillOval(w / 2 - d / 2, screen.y + sh + (bottomBand - d) / 2, d, d);
            g.setColor(new Color(0x48484a));
            g.setStroke(new BasicStroke(3f));
            g.drawOval(w / 2 - d / 2, screen.y + sh + (bottomBand - d) / 2, d, d);
            g.setColor(new Color(0x0a0a0c));
            g.fillRoundRect(w / 2 - d, b + topBand / 2 - 6, d * 2, 12, 12, 12);
        }
        Rectangle hinge = null;
        if (isFoldable()) {
            hinge = "horizontal".equals(foldOrientation) ? new Rectangle(0, h / 2, w, 0) : new Rectangle(w / 2, 0, 0, h);
            g.setColor(new Color(0x5a5a60));
            if (hinge.width == 0) {
                g.fillRoundRect(w / 2 - 8, b / 5, 16, b * 3 / 5, 8, 8);
                g.fillRoundRect(w / 2 - 8, h - b + b / 5, 16, b * 3 / 5, 8, 8);
            } else {
                g.fillRoundRect(b / 5, h / 2 - 8, b * 3 / 5, 16, 8, 8);
                g.fillRoundRect(w - b + b / 5, h / 2 - 8, b * 3 / 5, 16, 8, 8);
            }
        } else if (!isTablet()) {
            // Side buttons.
            g.setColor(new Color(0x5a5a60));
            g.fillRoundRect(w - 8, h / 4, 10, h / 10, 6, 6);
            g.fillRoundRect(-2, h / 5, 10, h / 16, 6, 6);
            g.fillRoundRect(-2, h / 5 + h / 14, 10, h / 16, 6, 6);
        }
        g.dispose();

        int safeTop = px(safeTopPt);
        int safeBottom = px(safeBottomPt);
        if (cut != null && safeTop < cut.y + cut.height) {
            safeTop = cut.y + cut.height;
        }
        boolean android = !isIOS();
        StringBuilder p = new StringBuilder();
        p.append("# ").append(label).append(" - Codename One programmatic simulator skin\n");
        p.append("touch=true\n");
        p.append("platformName=").append(platform).append('\n');
        p.append("overrideNames=").append(overrides()).append('\n');
        p.append("tablet=").append(isTablet()).append('\n');
        p.append("ppi=").append(ppi).append('\n');
        p.append("pixelRatio=").append(ppi / 25.4).append('\n');
        String font = android ? "Roboto" : "Helvetica Neue";
        p.append("systemFontFamily=").append(font).append('\n');
        p.append("proportionalFontFamily=").append(font).append('\n');
        p.append("monospaceFontFamily=").append(android ? "Monospaced" : "Courier").append('\n');
        p.append("keyboardType=3\n");
        p.append("softbuttonCount=0\n");
        p.append("roundScreen=true\n");
        p.append("displayX=").append(screen.x).append('\n');
        p.append("displayY=").append(screen.y).append('\n');
        p.append("displayWidth=").append(sw).append('\n');
        p.append("displayHeight=").append(sh).append('\n');
        p.append("safePortraitX=0\nsafePortraitY=").append(safeTop).append('\n');
        p.append("safePortraitWidth=").append(sw).append('\n');
        p.append("safePortraitHeight=").append(sh - safeTop - safeBottom).append('\n');
        // Turned clockwise, the top of the device is on the right.
        p.append("safeLandscapeX=").append(safeBottom).append("\nsafeLandscapeY=0\n");
        p.append("safeLandscapeWidth=").append(sh - safeTop - safeBottom).append('\n');
        p.append("safeLandscapeHeight=").append(sw).append('\n');
        if (cut != null) {
            p.append("cutouts=").append(cut.x).append(',').append(cut.y).append(',')
                    .append(cut.width).append(',').append(cut.height).append('\n');
        }

        BufferedImage cover = null;
        if (isFoldable()) {
            boolean vertical = hinge.width == 0;
            p.append("foldable=true\n");
            p.append("foldOrientation=").append(vertical ? "vertical" : "horizontal").append('\n');
            p.append("foldType=continuous\n");
            p.append("crease=true\n");
            p.append("foldPostures=flat,half,closed\n");
            p.append("hingePortrait=").append(rect(hinge)).append('\n');
            p.append("hingeLandscape=").append(rect(rotateRect(hinge, h))).append('\n');
            // The cover display is in its own pixels, at its own density, so
            // its body is sized around it rather than cut from the inner one.
            int cb = Math.max(24, Math.round(Math.min(coverWidth, coverHeight) * 0.04f));
            int cw = coverWidth + cb * 2;
            int ch = coverHeight + cb * 2;
            if (!vertical) {
                // A flip's cover sits in the top half of the closed body,
                // which is as wide as the open device.
                int scaleW = Math.round(w * (float) coverPpi / ppi);
                cw = Math.max(cw, scaleW);
                ch = Math.max(ch, Math.round(h / 2f * (float) coverPpi / ppi));
            }
            Rectangle coverScreen = new Rectangle((cw - coverWidth) / 2, cb, coverWidth, coverHeight);
            int cr = Math.round(Math.min(coverWidth, coverHeight) * 0.09f);
            cover = body(cw, ch, cr + cb);
            g = gfx(cover);
            screenRecess(g, coverScreen, cr);
            Rectangle coverCut = new Rectangle(coverWidth / 2 - 22, 30, 44, 44);
            g.setColor(new Color(0x0a0a0c));
            g.fillOval(coverScreen.x + coverCut.x, coverScreen.y + coverCut.y, coverCut.width, coverCut.height);
            g.dispose();
            p.append("coverPortraitScreenX=").append(coverScreen.x).append('\n');
            p.append("coverPortraitScreenY=").append(coverScreen.y).append('\n');
            p.append("coverPortraitScreenWidth=").append(coverScreen.width).append('\n');
            p.append("coverPortraitScreenHeight=").append(coverScreen.height).append('\n');
            Rectangle coverL = rotateRect(coverScreen, ch);
            p.append("coverLandscapeScreenX=").append(coverL.x).append('\n');
            p.append("coverLandscapeScreenY=").append(coverL.y).append('\n');
            p.append("coverLandscapeScreenWidth=").append(coverL.width).append('\n');
            p.append("coverLandscapeScreenHeight=").append(coverL.height).append('\n');
            p.append("coverPpi=").append(coverPpi).append('\n');
            p.append("coverCutouts=").append(rect(coverCut)).append('\n');
        }

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zos = new ZipOutputStream(bytes);
        try {
            put(zos, "skin.png", png(skin));
            put(zos, "skin_l.png", png(rotate(skin)));
            put(zos, "skin_map.png", png(map(w, h, screen)));
            put(zos, "skin_map_l.png", png(rotate(map(w, h, screen))));
            if (cover != null) {
                put(zos, "cover.png", png(cover));
                put(zos, "cover_l.png", png(rotate(cover)));
            }
            put(zos, "skin.properties", p.toString().getBytes("UTF-8"));
            if (theme != null) {
                put(zos, "theme.res", theme);
            }
        } finally {
            zos.close();
        }
        return bytes.toByteArray();
    }

    /// A watch face: the geometry the bundled watch skins used to be
    /// generated with (tools/watch-skins), now drawn on demand.
    ///
    /// The display recess is cleared to transparent, never painted. A round
    /// face is a `roundScreen` skin, which the simulator paints OVER the UI so
    /// the bezel masks the corners -- a recess filled black there covers the
    /// whole app, which is the black watch screen this replaced.
    private byte[] watchArchive(byte[] theme) throws IOException {
        int dw = width;
        int dh = height;
        boolean circular = isRoundWatch();
        // Proportional bezel; the crown sits on the right edge.
        int marginX = Math.max(24, Math.round(dw * 0.177f));
        int marginTop = Math.max(30, Math.round(dh * 0.186f));
        int imgW = dw + marginX * 2;
        int imgH = dh + marginTop * 2;
        BufferedImage skin = new BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = gfx(skin);
        int bodyArc = Math.min(imgW, imgH) / 3;
        g.setColor(new Color(0x1c1c1e));
        g.fill(new RoundRectangle2D.Float(0, 0, imgW, imgH, bodyArc, bodyArc));
        g.setStroke(new BasicStroke(3f));
        g.setColor(new Color(0x3a3a3c));
        g.draw(new RoundRectangle2D.Float(6, 6, imgW - 12, imgH - 12, bodyArc - 6, bodyArc - 6));
        // Rotary input (Digital Crown / rotating side button) and a side button.
        g.setColor(new Color(0x5a5a5e));
        g.fillRoundRect(imgW - 10, imgH / 2 - 34, 16, 68, 10, 10);
        g.fillRoundRect(imgW - 8, imgH / 2 + 48, 12, 54, 8, 8);
        g.setComposite(AlphaComposite.Clear);
        if (circular) {
            g.fillOval(marginX, marginTop, dw, dh);
        } else {
            int r = watchCornerRadius(dw, dh);
            g.fill(new RoundRectangle2D.Float(marginX, marginTop, dw, dh, r * 2, r * 2));
        }
        g.dispose();
        Rectangle screen = new Rectangle(marginX, marginTop, dw, dh);

        // Safe area. A rounded rectangle loses its corners: a point inset by
        // d on both axes is inside the arc when d >= r * (1 - 1/sqrt(2)), and
        // that uniform inset is what CN1WatchHost publishes on the device. A
        // circle costs about 15% a side on both axes.
        int cornerInset = circular ? 0
                : (int) Math.ceil(watchCornerRadius(dw, dh) * (1.0 - 1.0 / Math.sqrt(2.0)));
        int inset = circular ? Math.round(dh * 0.15f) : cornerInset;
        int insetX = circular ? Math.round(dw * 0.15f) : cornerInset;
        boolean android = !isIOS();
        StringBuilder p = new StringBuilder();
        p.append("# ").append(label).append(" - Codename One programmatic simulator skin\n");
        p.append("touch=true\n");
        // ppi in the units the sizes are in: logical points on Apple (the
        // ~163 the device reports), physical pixels on Wear.
        p.append("ppi=").append(ppi).append('\n');
        p.append("smallFontSize=").append(Math.round(dw * 0.045f)).append('\n');
        p.append("mediumFontSize=").append(Math.round(dw * 0.06f)).append('\n');
        p.append("largeFontSize=").append(Math.round(dw * 0.08f)).append('\n');
        // Helvetica is what flips the loader's isIOS flag, so Wear must not say it.
        p.append("systemFontFamily=").append(android ? "Roboto" : "Helvetica Neue").append('\n');
        p.append("proportionalFontFamily=").append(android ? "Roboto" : "Helvetica Neue").append('\n');
        p.append("monospaceFontFamily=").append(android ? "Droid Sans Mono" : "Courier").append('\n');
        p.append("keyboardType=3\n");
        p.append("softbuttonCount=0\n");
        p.append("platformName=").append(platform).append('\n');
        p.append("overrideNames=").append(android ? "watch,android,android-watch" : "watch,ios,applewatch").append('\n');
        p.append("watch=true\n");
        // Only a genuinely circular face is a round screen: Apple Watch is a
        // rounded rectangle, and an inscribed-circle safe area wastes a third of it.
        p.append("roundScreen=").append(circular).append('\n');
        p.append("displayX=").append(screen.x).append('\n');
        p.append("displayY=").append(screen.y).append('\n');
        p.append("displayWidth=").append(dw).append('\n');
        p.append("displayHeight=").append(dh).append('\n');
        // There is no landscape watch: the landscape values are the portrait
        // ones, matching the portrait art used for both.
        for (String o : new String[] {"Portrait", "Landscape"}) {
            p.append("safe").append(o).append("X=").append(insetX).append('\n');
            p.append("safe").append(o).append("Y=").append(inset).append('\n');
            p.append("safe").append(o).append("Width=").append(dw - insetX * 2).append('\n');
            p.append("safe").append(o).append("Height=").append(dh - inset * 2).append('\n');
        }

        byte[] skinPng = png(skin);
        // The map is required for every face: initializeCoordinates reads the
        // screen rectangle from it, and a non-round skin without one NPEs.
        byte[] mapPng = png(map(imgW, imgH, screen));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zos = new ZipOutputStream(bytes);
        try {
            put(zos, "skin.png", skinPng);
            put(zos, "skin_l.png", skinPng);
            put(zos, "skin_map.png", mapPng);
            put(zos, "skin_map_l.png", mapPng);
            put(zos, "skin.properties", p.toString().getBytes("UTF-8"));
            if (theme != null) {
                put(zos, "theme.res", theme);
            }
        } finally {
            zos.close();
        }
        return bytes.toByteArray();
    }

    private String overrides() {
        if (isIOS()) {
            return isTablet() ? "tablet,ios,ipad" : "phone,ios,iphone";
        }
        return isTablet() ? "tablet,android,android-tab" : "phone,android,android-phone";
    }

    static String rect(Rectangle r) {
        return r.x + "," + r.y + "," + r.width + "," + r.height;
    }

    /// A rectangle in an image of height `h`, after the clockwise turn the
    /// simulator gives every landscape skin.
    static Rectangle rotateRect(Rectangle r, int h) {
        return new Rectangle(h - r.y - r.height, r.x, r.height, r.width);
    }

    private static BufferedImage body(int w, int h, int arc) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = gfx(img);
        g.setPaint(new GradientPaint(0, 0, new Color(0x8e8e93), w, h, new Color(0x4a4a4f)));
        g.fill(new RoundRectangle2D.Float(0, 0, w, h, arc * 2, arc * 2));
        g.setColor(new Color(0x1c1c1e));
        g.fill(new RoundRectangle2D.Float(6, 6, w - 12, h - 12, arc * 2 - 8, arc * 2 - 8));
        g.setStroke(new BasicStroke(2f));
        g.setColor(new Color(0x3a3a3c));
        g.draw(new RoundRectangle2D.Float(10, 10, w - 20, h - 20, arc * 2 - 14, arc * 2 - 14));
        g.dispose();
        return img;
    }

    private static void screenRecess(Graphics2D g, Rectangle s, int radius) {
        g.setComposite(AlphaComposite.Clear);
        g.fill(new RoundRectangle2D.Float(s.x, s.y, s.width, s.height, radius * 2, radius * 2));
        g.setComposite(AlphaComposite.SrcOver);
    }

    private static BufferedImage map(int w, int h, Rectangle screen) {
        BufferedImage m = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = m.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.setColor(Color.BLACK);
        g.fillRect(screen.x, screen.y, screen.width, screen.height);
        g.dispose();
        return m;
    }

    private static BufferedImage rotate(BufferedImage src) {
        BufferedImage out = new BufferedImage(src.getHeight(), src.getWidth(),
                src.getType() == BufferedImage.TYPE_INT_RGB ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.translate(src.getHeight(), 0);
        g.rotate(Math.PI / 2);
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return out;
    }

    private static Graphics2D gfx(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        return g;
    }

    private static byte[] png(BufferedImage img) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        ImageIO.write(img, "png", b);
        return b.toByteArray();
    }

    private static void put(ZipOutputStream zos, String name, byte[] data) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(data);
        zos.closeEntry();
    }
}
