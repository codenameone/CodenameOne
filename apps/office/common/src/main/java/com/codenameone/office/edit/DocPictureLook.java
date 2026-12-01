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
package com.codenameone.office.edit;

import com.codename1.ui.FontImage;
import com.codename1.wordprocessing.PictureFormat;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;

/// The Picture Format commands that change how a picture is shown rather than where: crop,
/// border, transparency, corrections, color, effects and picture styles. Each works on the
/// picture `DocPictures` finds, asks when run from the toolbar and takes its answer as an
/// argument too.
final class DocPictureLook {
    private static final String ADJUST = "Adjust";
    private static final String STYLES = "Picture Styles";
    private static final String NO_STYLE = "There is no such picture style";
    private static final String[] STYLE_LABELS = {"Plain", "Simple frame", "Thick black frame",
        "Drop shadow", "Framed with shadow", "Soft"};
    private final DocPictures pictures;

    DocPictureLook(DocPictures pictures) {
        this.pictures = pictures;
    }

    void register(CommandSet set) {
        set.add(pictures.pictureCommand("picture.crop", "Size", "Crop", FontImage.MATERIAL_CROP, a -> {
            String v = Ask.value("Crop", "Percent cut from the left, top, right and bottom, as in 10 0 10 0",
                    "0 0 0 0");
            if (v != null) {
                crop(v);
            }
        }).arg("percent cut from the left, top, right and bottom", this::crop));
        set.add(pictures.pictureCommand("picture.border", STYLES, "Picture border",
                FontImage.MATERIAL_BORDER_OUTER, a -> {
                    String v = Ask.value("Picture border", "A color as #rrggbb and a width in points, or none",
                            "#000000 1");
                    if (v != null) {
                        border(v);
                    }
                }).arg("a color as #rrggbb and a width in points, a width alone, or none", this::border));
        set.add(pictures.pictureCommand("picture.transparency", ADJUST, "Transparency",
                FontImage.MATERIAL_OPACITY, a -> {
                    String v = Ask.value("Transparency", "Percent, from 0 (opaque) to 100", "50");
                    if (v != null) {
                        transparency(v);
                    }
                }).arg("percent, from 0 to 100", this::transparency));
        set.add(pictures.pictureCommand("picture.corrections", ADJUST, "Corrections",
                FontImage.MATERIAL_BRIGHTNESS_6, a -> {
                    String v = Ask.value("Corrections",
                            "Brightness and contrast in percent, -100 to 100, as in 20 10", "0 0");
                    if (v != null) {
                        corrections(v);
                    }
                }).arg("brightness and contrast in percent", this::corrections));
        set.add(pictures.pictureCommand("picture.color", ADJUST, "Color", FontImage.MATERIAL_PALETTE, a -> {
            Runnable[] acts = {() -> color("color"), () -> color("grayscale")};
            Ask.choose(a, "Color", new String[] {"Original color", "Grayscale"}, -1, acts);
        }).arg("color or grayscale", this::color));
        set.add(pictures.pictureCommand("picture.effects", STYLES, "Picture effects", FontImage.MATERIAL_FILTER_DRAMA, a -> {
            Runnable[] acts = {() -> effects("none"), () -> effects("shadow")};
            Ask.choose(a, "Picture effects", new String[] {"No shadow", "Drop shadow"}, -1, acts);
        }).arg("shadow or none", this::effects));
        set.add(pictures.pictureCommand("picture.style", STYLES, "Picture styles", FontImage.MATERIAL_STYLE, a -> {
            Runnable[] acts = new Runnable[STYLE_LABELS.length];
            for (int i = 0; i < acts.length; i++) {
                final String s = STYLE_LABELS[i];
                acts[i] = () -> style(s);
            }
            Ask.choose(a, "Picture styles", STYLE_LABELS, -1, acts);
        }).arg("plain, simple frame, thick black frame, drop shadow, framed with shadow or soft", this::style));
    }

    private static boolean digit(String v, int i) {
        return i < v.length() && v.charAt(i) >= '0' && v.charAt(i) <= '9';
    }

    /// The whole numbers in `v`, at most `max` of them, in order.
    static int[] numbers(String v, int max) {
        int[] out = new int[max];
        int n = 0;
        int i = 0;
        while (i < v.length() && n < max) {
            if (digit(v, i) || v.charAt(i) == '-' && digit(v, i + 1)) {
                int j = i + 1;
                while (digit(v, j) || j < v.length() && v.charAt(j) == '.') {
                    j++;
                }
                out[n++] = Math.round(Ask.number(v.substring(i, j), 0));
                i = j;
            } else {
                i++;
            }
        }
        int[] got = new int[n];
        System.arraycopy(out, 0, got, 0, n);
        return got;
    }

    private String crop(String v) {
        int[] n = numbers(v, 4);
        if (n.length != 1 && n.length != 4) {
            return "Give one percentage for every side, or four for left, top, right and bottom";
        }
        final int[] c = n.length == 1 ? new int[] {n[0], n[0], n[0], n[0]} : n;
        for (int x : c) {
            if (x < 0 || x > 90) {
                return "Each side is 0 to 90 percent";
            }
        }
        return pictures.edit(p -> p.withFormat(p.format.withCrop(c[0], c[1], c[2], c[3])));
    }

    private String border(String v) {
        String t = v.trim();
        if ("none".equalsIgnoreCase(t)) {
            return pictures.edit(p -> p.withFormat(p.format.withBorder(-1, 0)));
        }
        int hash = t.indexOf('#');
        if (hash < 0 && Ask.number(t, -1) > 0) {
            // a width alone draws a black border
            t = "#000000 " + t;
            hash = 0;
        }
        if (hash < 0 || hash + 7 > t.length()) {
            return "Give a color as #rrggbb, or none";
        }
        final int color;
        try {
            color = Integer.parseInt(t.substring(hash + 1, hash + 7), 16);
        } catch (NumberFormatException e) {
            return "Give a color as #rrggbb, or none";
        }
        String rest = t.substring(hash + 7).trim();
        final float width = rest.length() == 0 ? 1 : Ask.number(rest, -1);
        if (width < 0.25f || width > 12) {
            return "The width is 0.25 to 12 points";
        }
        return pictures.edit(p -> p.withFormat(p.format.withBorder(color, width)));
    }

    private String transparency(String v) {
        final int[] n = numbers(v, 1);
        if (n.length != 1 || n[0] < 0 || n[0] > 100) {
            return "Give a percentage from 0 to 100";
        }
        return pictures.edit(p -> p.withFormat(p.format.withTransparency(n[0])));
    }

    private String corrections(String v) {
        int[] got = numbers(v, 2);
        // brightness alone keeps the contrast
        final int[] n = got.length == 1 ? new int[] {got[0], Integer.MIN_VALUE} : got;
        if (n.length != 2 || n[1] != Integer.MIN_VALUE && Math.abs(n[1]) > 100 || Math.abs(n[0]) > 100) {
            return "Give brightness and contrast, each -100 to 100";
        }
        return pictures.edit(p -> p.withFormat(p.format.withCorrections(n[0],
                n[1] == Integer.MIN_VALUE ? p.format.contrast : n[1])));
    }

    private String color(String v) {
        String t = v.trim();
        final boolean gray = "grayscale".equalsIgnoreCase(t) || "greyscale".equalsIgnoreCase(t)
                || "gray".equalsIgnoreCase(t) || "grey".equalsIgnoreCase(t);
        if (!gray && !"color".equalsIgnoreCase(t) && !"original".equalsIgnoreCase(t)) {
            return "Say color or grayscale";
        }
        return pictures.edit(p -> p.withFormat(p.format.withGrayscale(gray)));
    }

    private String effects(String v) {
        String t = v.trim();
        final boolean on = "shadow".equalsIgnoreCase(t);
        if (!on && !"none".equalsIgnoreCase(t)) {
            return "Say shadow or none";
        }
        return pictures.edit(p -> p.withFormat(p.format.withShadow(on)));
    }

    private String style(String v) {
        String t = v.trim();
        int found = -1;
        for (int k = 0; k < STYLE_LABELS.length; k++) {
            if (STYLE_LABELS[k].equalsIgnoreCase(t)) {
                found = k;
            }
        }
        if (found < 0) {
            return NO_STYLE;
        }
        final int which = found;
        return pictures.edit(p -> p.withFormat(styled(p.format, which)));
    }

    /// A style keeps the crop and the corrections and sets the border, shadow and transparency.
    private static PictureFormat styled(PictureFormat f, int which) {
        PictureFormat base = f.withBorder(-1, 0).withShadow(false).withTransparency(0);
        switch (which) {
            case 1:
                return base.withBorder(0x000000, 1);
            case 2:
                return base.withBorder(0x000000, 6);
            case 3:
                return base.withShadow(true);
            case 4:
                return base.withBorder(0xffffff, 6).withShadow(true);
            case 5:
                return base.withTransparency(20).withShadow(true);
            default:
                return base;
        }
    }
}
