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
package com.codename1.impl.javase;

import com.codename1.components.ImageViewer;
import com.codename1.components.Switch;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Label;
import com.codename1.ui.Painter;
import com.codename1.ui.Slider;
import com.codename1.ui.TextArea;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.plaf.Border;
import com.codename1.ui.plaf.Style;
import java.lang.reflect.Field;
import java.util.Arrays;

/// Writes the component tree of a form as lines of text, which is what `cn1:ui-diff` compares
/// two versions of a screen by.
///
/// The project skill's `DumpForm.java` describes the format and writes the same lines for an
/// application it starts itself; `FormModelWriterTest` holds the two equal. It keeps a copy of
/// its own because it also runs against releases that do not have this class.
final class FormModelWriter {
    private FormModelWriter() {
    }

    /// The model of `f`; to be called on the EDT.
    static String write(Form f) {
        StringBuilder out = new StringBuilder("# cn1-form-model v1\n");
        out.append("DISPLAY\t").append(f.getWidth()).append('\t').append(f.getHeight()).append('\n');
        out.append("TIME\t").append(System.currentTimeMillis()).append('\n');
        dump(f, 0, out);
        return out.toString();
    }

    private static void dump(Component c, int depth, StringBuilder out) {
        Style s = c.getStyle();
        Border b = s.getBorder();
        String[] bt = borderType(b);
        String layout = "-";
        if (c instanceof Container && ((Container) c).getLayout() != null) {
            layout = ((Container) c).getLayout().getClass().getSimpleName();
            if (((Container) c).getLayout() instanceof BoxLayout) {
                int axis = ((BoxLayout) ((Container) c).getLayout()).getAxis();
                layout += (axis == BoxLayout.X_AXIS || axis == BoxLayout.X_AXIS_NO_GROW) ? "-X" : "-Y";
            }
        }
        out.append("C\t").append(depth)
           .append('\t').append(c.getClass().getSimpleName())
           .append('\t').append(nz(c.getUIID()))
           .append('\t').append(c.getAbsoluteX())
           .append('\t').append(c.getAbsoluteY())
           .append('\t').append(c.getWidth())
           .append('\t').append(c.getHeight())
           .append('\t').append(c.isScrollableX() ? 1 : 0)
           .append('\t').append(c.isScrollableY() ? 1 : 0)
           .append('\t').append(c.isScrollVisible() ? 1 : 0)
           .append('\t').append(s.getBgTransparency() == (byte) 0xff || (s.getBgTransparency() & 0xff) == 255 ? 1 : 0)
           .append('\t').append(hex(s.getBgColor()))
           .append('\t').append(s.getBgTransparency() & 0xff)
           .append('\t').append(bt[0])
           .append('\t').append(bt[1])
           .append('\t').append(layout)
           .append('\t').append(nz(c.getName()))
           .append('\t').append(text(c))
           .append('\n');
        style(c, s, out);
        if (c instanceof Container) {
            Container cnt = (Container) c;
            for (int i = 0; i < cnt.getComponentCount(); i++) {
                dump(cnt.getComponentAt(i), depth + 1, out);
            }
        }
    }

    /// The S line: what a stylesheet or a setter changes without moving anything.
    private static void style(Component c, Style s, StringBuilder out) {
        boolean selected = c instanceof Button && ((Button) c).isSelected();
        out.append("S\t").append(c.getClass().getName())
           .append('\t').append(hex(s.getFgColor()))
           .append('\t').append(font(s.getFont()))
           .append('\t').append(s.getPaddingTop()).append(',').append(s.getPaddingRightNoRTL())
           .append(',').append(s.getPaddingBottom()).append(',').append(s.getPaddingLeftNoRTL())
           .append('\t').append(s.getMarginTop()).append(',').append(s.getMarginRightNoRTL())
           .append(',').append(s.getMarginBottom()).append(',').append(s.getMarginLeftNoRTL())
           .append('\t').append(s.getAlignment())
           .append('\t').append(s.getOpacity())
           .append('\t').append(s.getTextDecoration())
           .append('\t').append(!c.isEnabled() ? "disabled" : selected ? "selected" : "-")
           .append('\t').append(icon(c))
           .append('\t').append(drawn(s))
           .append('\t').append(value(c))
           .append('\t').append(hint(c))
           .append('\t').append(drawnBy(c, s))
           .append('\n');
    }

    /// What an empty field shows instead of its text.
    // cn1-sync: form-model-hint
    private static String hint(Component c) {
        String text = c instanceof TextArea ? ((TextArea) c).getText() : "-";
        return text == null || text.length() == 0 ? nz(oneLine(((TextArea) c).getHint())) : "-";
    }

    /// The class that draws `c`, or "-" when the application gave it a painter: its own class or the
    /// first above it with a method that is given a Graphics. A label the application made a class of
    /// for its listener, or for its size, shows what any label does.
    // cn1-sync: form-model-drawnBy
    private static String drawnBy(Component c, Style s) {
        Painter p = s.getBgPainter();
        // The one every component has is a class in Component. A chain of painters can have any in it.
        if (p != null && !p.getClass().getName().startsWith("com.codename1.ui.Component$")) {
            return "-";
        }
        Class<?> k = c.getClass();
        while (k != Component.class && !draws(k)) {
            k = k.getSuperclass();
        }
        return k.getName();
    }

    // cn1-sync: form-model-draws
    private static boolean draws(Class<?> k) {
        try {
            for (java.lang.reflect.Method m : k.getDeclaredMethods()) {
                if (Arrays.asList(m.getParameterTypes()).contains(Graphics.class)) {
                    return true;
                }
            }
            return false;
        } catch (LinkageError without) {
            return true;   // a class it names is not there, and what its methods are cannot be told
        }
    }

    /// What a component is set to that is neither words nor a picture.
    // cn1-sync: form-model-value
    private static String value(Component c) {
        String v = c instanceof Slider ? String.valueOf(((Slider) c).getProgress())
                : c instanceof Switch ? ((Switch) c).isValue() ? "on" : "off" : "";
        // hidden is not shown either: setHidden collapses it to nothing where it stands
        return c.isVisible() && !c.isHidden() ? v.length() == 0 ? "-" : v : v.length() == 0 ? "invisible" : "invisible " + v;
    }

    // cn1-sync: form-model-font
    private static String font(com.codename1.ui.Font f) {
        if (f == null) {
            return "-";
        }
        Object n = f.getNativeFont();
        if (n instanceof java.awt.Font) {
            java.awt.Font a = (java.awt.Font) n;
            return a.getFontName().replace('\t', ' ') + "@" + Math.round(a.getSize2D() * 10) / 10.0;
        }
        return f.getFace() + "/" + f.getStyle() + "/" + f.getSize() + "@" + f.getHeight();
    }

    /// Size and checksum of a label's icon or a viewer's picture, so a swapped icon of the same size shows.
    // cn1-sync: form-model-icon
    private static String icon(Component c) {
        com.codename1.ui.Image i = c instanceof Label ? ((Label) c).getIcon()
                : c instanceof ImageViewer ? ((ImageViewer) c).getImage() : null;
        if (i == null) {
            return "-";
        }
        // Drawn, because an icon font's glyph, an SVG or a timeline has no pixels to read; a large
        // one is drawn smaller.
        int w = Math.max(1, Math.min(256, i.getWidth()));
        int h = Math.max(1, Math.min(256, i.getHeight()));
        com.codename1.ui.Image drawn = com.codename1.ui.Image.createImage(w, h, 0);
        drawn.getGraphics().drawImage(i, 0, 0, w, h);
        return i.getWidth() + "x" + i.getHeight() + ":" + crc(drawn.getRGB());
    }

    /// What the border draws and what the background does, as two checksums: neither a type nor
    /// a colour tells one corner radius, shadow, picture or gradient from another. Drawn on a
    /// component of one size, so that one which only grew is not restyled as well.
    // cn1-sync: form-model-drawn
    private static String drawn(Style s) {
        Style border = plain(s);
        border.setBgImage(null);
        border.setBackgroundType(Style.BACKGROUND_NONE);
        Style background = plain(s);
        background.setBorder(null);
        return checksum(border) + "\t" + checksum(background);
    }

    /// A copy of `s` without what the other fields say.
    // cn1-sync: form-model-plain
    private static Style plain(Style s) {
        Style own = new Style(s);
        own.setBgPainter(null);
        own.setBgColor(0x808080);
        own.setFgColor(0);
        own.setBgTransparency(255);
        own.setOpacity(255);
        return own;
    }

    private static String checksum(Style s) {
        Label on = new Label();
        on.setUnselectedStyle(s);
        on.setWidth(120);
        on.setHeight(80);
        com.codename1.ui.Image img = com.codename1.ui.Image.createImage(120, 80, 0);
        try {
            on.paintComponent(img.getGraphics(), true);
        } catch (RuntimeException ex) {
            return "-";   // a border or a painter that only works where the application put it
        }
        int[] rgb = img.getRGB();
        boolean plain = true;
        for (int p : rgb) {
            plain &= p == rgb[0];
        }
        return plain ? "-" : crc(rgb);
    }

    // cn1-sync: form-model-crc
    private static String crc(int[] rgb) {
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        for (int p : rgb) {
            crc.update(p >>> 24);
            crc.update(p >> 16);
            crc.update(p >> 8);
            crc.update(p);
        }
        return Long.toHexString(crc.getValue());
    }

    /// Returns {borderTypeName, isImage("1"/"0")}.
    // cn1-sync: form-model-borderType
    private static String[] borderType(Border b) {
        if (b == null) {
            return new String[]{"none", "0"};
        }
        String cls = b.getClass().getSimpleName();
        if (!"Border".equals(cls)) {
            // RoundBorder / RoundRectBorder / custom - vector, not image.
            return new String[]{cls, "0"};
        }
        if (b.isEmptyBorder()) {
            return new String[]{"empty", "0"};
        }
        // Base Border: read the private int 'type' and compare to the IMAGE_* ids.
        try {
            Field tf = Border.class.getDeclaredField("type");
            tf.setAccessible(true);
            int type = tf.getInt(b);
            for (String name : new String[]{"TYPE_IMAGE", "TYPE_IMAGE_SCALED",
                    "TYPE_IMAGE_HORIZONTAL", "TYPE_IMAGE_VERTICAL"}) {
                Field cf = Border.class.getDeclaredField(name);
                cf.setAccessible(true);
                if (cf.getInt(null) == type) {
                    return new String[]{"image", "1"};
                }
            }
        } catch (ReflectiveOperationException ignore) {
            // Then the border is drawn from lines as far as anyone can tell.
        }
        return new String[]{"line", "0"};
    }

    // cn1-sync: form-model-text
    private static String text(Component c) {
        String t = null;
        if (c instanceof Label) {
            t = ((Label) c).getText();
        } else if (c instanceof TextArea) {
            t = ((TextArea) c).getText();
            if (t != null && !t.isEmpty() && (((TextArea) c).getConstraint() & TextArea.PASSWORD) != 0) {
                // The field hides it, and a model is kept in files and shown to others.
                t = "********";
            }
        }
        return oneLine(t);
    }

    // cn1-sync: form-model-oneLine
    private static String oneLine(String t) {
        return t == null ? "" : t.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
    }

    // cn1-sync: form-model-hex
    private static String hex(int rgb) {
        return Integer.toHexString(0x1000000 | rgb & 0xffffff).substring(1);
    }

    // cn1-sync: form-model-nz
    private static String nz(String s) {
        return (s == null || s.isEmpty()) ? "-" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }
}
