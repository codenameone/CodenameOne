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

import com.codename1.system.Lifecycle;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.TextArea;
import com.codename1.ui.css.CSSThemeCompiler;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.MutableResource;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import javax.swing.JPanel;

/// Plays a compiled prototype in a process of its own, the way a person does: it starts the
/// app class, sends pointer events to the display and prints the form that shows after each.
///
/// Arguments: the app class, the project's `src/main/css`, then the steps: `tap NAME`,
/// `drag NAME` (pressed on it and released well below), `turn` (the phone,
/// on its side or back up), `back` (the form's back command), `type NAME` and `rects CLASS`
/// (shows a form and prints where each of its components is, in dp).
public final class PrototypeDriver {
    private PrototypeDriver() {
    }

    public static void main(String[] args) {
        try {
            play(args);
        } catch (Exception ex) {
            // The display's thread would keep the process, and the test, waiting.
            ex.printStackTrace();
            System.exit(1);
        }
    }

    private static void play(String[] args) throws Exception {
        java.io.PrintStream out = System.out;
        System.setOut(System.err);
        System.setProperty("cn1.javase.pixelMilliRatio", String.valueOf(Prototype.PIXELS_PER_MM));
        // The port asks its parent for the size; resizing a real one looks for a window.
        int[] size = {Prototype.SHOT_WIDTH, Prototype.SHOT_HEIGHT};
        Display.init(new JPanel() {
            @Override
            public int getWidth() {
                return size[0];
            }

            @Override
            public int getHeight() {
                return size[1];
            }
        });
        String[] css = new File(args[1]).list();
        java.util.Arrays.sort(css);
        for (String f : css) {
            if (!"theme.css".equals(f)) {
                MutableResource res = new MutableResource();
                String text = new String(Files.readAllBytes(new File(args[1], f).toPath()), StandardCharsets.UTF_8);
                new CSSThemeCompiler().compile(text, res, "Theme");
                Display.getInstance().callSeriallyAndWait(() -> UIManager.getInstance().addThemeProps(res.getTheme("Theme")));
            }
        }
        Lifecycle app = (Lifecycle) Class.forName(args[0]).getDeclaredConstructor().newInstance();
        Display.getInstance().callSeriallyAndWait(app::runApp);
        out.println("start " + showing());
        for (int i = 2; i < args.length; i++) {
            String step = args[i];
            String said = step;
            if ("back".equals(step)) {
                boolean[] none = new boolean[1];
                Display.getInstance().callSeriallyAndWait(() -> {
                    Form f = CN.getCurrentForm();
                    none[0] = f.getBackCommand() == null;
                    if (!none[0]) {
                        f.getBackCommand().actionPerformed(new com.codename1.ui.events.ActionEvent(f));
                    }
                });
                said = none[0] ? "no back" : step;
            } else if ("turn".equals(step)) {
                int w = size[0];
                size[0] = size[1];
                size[1] = w;
                Display.getInstance().sizeChanged(size[0], size[1]);
                Thread.sleep(300);
            } else if ("rects".equals(step)) {
                Form f = (Form) create(args[++i]);
                Display.getInstance().callSeriallyAndWait(f::show);
                showing();
                Display.getInstance().callSeriallyAndWait(() -> rects(f, out));
                said = "end";
            } else {
                String name = args[++i];
                said = step + " " + name;
                int[] at = new int[2];
                Display.getInstance().callSeriallyAndWait(() -> {
                    Component c = find(CN.getCurrentForm(), name);
                    if (c == null) {
                        // Not a throw: that would leave the waiting thread waiting.
                        at[0] = -1;
                        return;
                    }
                    c.scrollRectToVisible(0, 0, c.getWidth(), c.getHeight(), c);
                    at[0] = c.getAbsoluteX() + c.getWidth() / 2;
                    at[1] = c.getAbsoluteY() + c.getHeight() / 2;
                    if ("type".equals(step)) {
                        ((TextArea) c).setText("rye");
                    }
                });
                if (at[0] < 0) {
                    out.println("no " + name + " on " + showing());
                    out.flush();
                    System.exit(1);
                }
                if (!"type".equals(step)) {
                    int drop = "drag".equals(step) ? CN.convertToPixels(12f) : 0;
                    Display.getInstance().pointerPressed(new int[]{at[0]}, new int[]{at[1]});
                    if (drop != 0) {
                        Display.getInstance().pointerDragged(new int[]{at[0]}, new int[]{at[1] + drop / 2});
                        Display.getInstance().pointerDragged(new int[]{at[0]}, new int[]{at[1] + drop});
                    }
                    Display.getInstance().pointerReleased(new int[]{at[0]}, new int[]{at[1] + drop});
                }
            }
            out.println(said + " " + showing());
        }
        out.flush();
        System.exit(0);
    }

    private static Object create(String cls) throws Exception {
        Class<?> c = Class.forName(cls);
        Object[] made = new Object[1];
        Display.getInstance().callSeriallyAndWait(() -> {
            try {
                made[0] = c.getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException ex) {
                ex.printStackTrace();
            }
        });
        return made[0];
    }

    /// `box x y w h rrggbb` for a component that paints a background, and
    /// `text x y w h lines rrggbb kind words` for the words it shows, both in dp.
    private static void rects(Container in, java.io.PrintStream out) {
        for (Component c : in) {
            com.codename1.ui.plaf.Style s = c.getStyle();
            if (s.getBgTransparency() != 0 && c.getWidth() > 0 && c.getHeight() > 0) {
                out.println("box " + dp(c.getAbsoluteX()) + dp(c.getAbsoluteY()) + dp(c.getWidth()) + dp(c.getHeight())
                        + hex(s.getBgColor()));
            }
            if (c instanceof TextArea) {
                TextArea t = (TextArea) c;
                boolean hint = t.getText().length() == 0 && t.getHint() != null && t.getHint().length() > 0;
                if (hint) {
                    words(t, t.getHintLabel().getStyle(), new String[]{t.getHint()}, "hint", out);
                } else {
                    String[] lines = new String[t.getLines()];
                    for (int i = 0; i < lines.length; i++) {
                        lines[i] = t.getTextAt(i).trim();
                    }
                    words(t, s, lines, t.isEditable() ? "typed" : "text", out);
                }
            } else if (c instanceof com.codename1.ui.Label && ((com.codename1.ui.Label) c).getText().length() > 0) {
                words(c, s, new String[]{((com.codename1.ui.Label) c).getText()}, "text", out);
            }
            if (c instanceof Container) {
                rects((Container) c, out);
            }
        }
    }

    private static void words(Component c, com.codename1.ui.plaf.Style s, String[] lines, String kind, java.io.PrintStream out) {
        int w = 0;
        for (String l : lines) {
            w = Math.max(w, s.getFont().stringWidth(l));
        }
        int left = c.getAbsoluteX() + s.getPaddingLeftNoRTL();
        int room = c.getWidth() - s.getPaddingLeftNoRTL() - s.getPaddingRightNoRTL();
        int x = s.getAlignment() == Component.CENTER ? left + (room - w) / 2 : s.getAlignment() == Component.RIGHT ? left + room - w : left;
        out.println("text " + dp(x) + dp(c.getAbsoluteY() + s.getPaddingTop()) + dp(w)
                + dp(c.getHeight() - s.getPaddingTop() - s.getPaddingBottom()) + lines.length + " " + hex(s.getFgColor()) + " " + kind
                + " " + String.join(" ", lines));
    }

    private static String dp(int px) {
        return px * Prototype.SHOT_WIDTH_DP / Prototype.SHOT_WIDTH + " ";
    }

    private static String hex(int rgb) {
        return String.format("%06x", rgb & 0xffffff);
    }

    /// The form showing once nothing moves any more, with the text of its first field.
    private static String showing() throws InterruptedException {
        String[] s = new String[1];
        for (int same = 0, wait = 0; same < 3 && wait < 100; wait++) {
            Thread.sleep(60);
            String was = s[0];
            Display.getInstance().callSeriallyAndWait(() -> {
                Form f = CN.getCurrentForm();
                String field = field(f);
                s[0] = f.getClass().getSimpleName() + (field == null || field.length() == 0 ? "" : "[" + field + "]");
            });
            same = s[0].equals(was) && !Display.getInstance().isInTransition() ? same + 1 : 0;
        }
        return s[0];
    }

    private static String field(Container in) {
        for (Component c : in) {
            String t = c instanceof Container ? field((Container) c)
                    : c instanceof TextArea && ((TextArea) c).isEditable() ? ((TextArea) c).getText() : null;
            if (t != null) {
                return t;
            }
        }
        return null;
    }

    private static Component find(Container in, String name) {
        for (Component c : in) {
            Component f = name.equals(c.getName()) ? c : c instanceof Container ? find((Container) c, name) : null;
            if (f != null) {
                return f;
            }
        }
        return null;
    }
}
