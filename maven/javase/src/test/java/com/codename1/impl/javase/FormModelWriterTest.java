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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.ui.Button;
import com.codename1.ui.CheckBox;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.Painter;
import com.codename1.ui.TextField;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.plaf.Border;
import com.codename1.ui.plaf.RoundRectBorder;
import java.io.File;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import javax.swing.JFrame;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// The simulator and the project skill's `DumpForm.java` each write the form model, and
/// `cn1:ui-diff` reads both: a field one of them writes differently is a change nobody made.
class FormModelWriterTest {
    private static final File TOOL = new File(System.getProperty("user.dir"),
            "../../scripts/initializr/common/src/main/resources/skill/tools/DumpForm.java");

    @Test
    void writesWhatDumpFormWrites(@TempDir Path classes) throws Exception {
        Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        Assumptions.assumeFalse(System.getProperty("java.specification.version").startsWith("1."),
                "DumpForm needs JDK 11");
        assertTrue(TOOL.isFile(), TOOL + " moved; this test has to follow it");
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        Assumptions.assumeTrue(javac != null, "no compiler in this runtime");
        assertEquals(0, javac.run(null, null, null, "-nowarn", "-proc:none", "-cp",
                System.getProperty("java.class.path"), "-d", classes.toString(), TOOL.getPath()));
        URLClassLoader loader = new URLClassLoader(new URL[]{classes.toUri().toURL()}, getClass().getClassLoader());
        final Method dump = loader.loadClass("DumpForm").getDeclaredMethod("dump", Component.class, int.class,
                StringBuilder.class);
        dump.setAccessible(true);

        JFrame frame = new JFrame();
        if (!Display.isInitialized()) {
            frame.getContentPane().setPreferredSize(new java.awt.Dimension(400, 600));
            frame.pack();
            Display.init(frame.getContentPane());
        }
        final String[] written = new String[2];
        final Throwable[] failure = new Throwable[1];
        Display.getInstance().callSeriallyAndWait(new Runnable() {
            @Override
            public void run() {
                try {
                    Form f = form();
                    written[0] = FormModelWriter.write(f);
                    StringBuilder out = new StringBuilder("# cn1-form-model v1\nDISPLAY\t400\t600\n");
                    dump.invoke(null, f, Integer.valueOf(0), out);
                    written[1] = out.toString();
                } catch (Exception e) {
                    failure[0] = e;
                }
            }
        });
        frame.dispose();
        if (failure[0] != null) {
            throw new AssertionError(failure[0]);
        }
        assertTrue(written[1].contains("disabled") && written[1].contains("\tselected\t")
                && written[1].contains("RoundRectBorder") && written[1].contains("BoxLayout-X"), written[1]);
        // An icon font's glyph has no pixels of its own to read, and is fingerprinted all the same.
        assertTrue(drawn(written[1], "Glyph", 10).matches("\\d+x\\d+:[0-9a-f]+"), written[1]);
        for (String set : new String[]{"\t40\t-\tcom.codename1.ui.Slider\n",
                "\ton\t-\tcom.codename1.components.Switch\n", "\tinvisible\t-\tcom.codename1.ui.Label\n", "\t9x8:",
                "\tYour name\t", "\ttwo lines\tQuiet\n"}) {
            assertTrue(written[1].contains(set), set.trim() + " in " + written[1]);
        }
        assertEquals(2, written[1].split("\tinvisible\t-\tcom.codename1.ui.Label\n", -1).length - 1,
                "the hidden label is not shown, as the invisible one is not: " + written[1]);
        // Who draws it: only the application knows what its own drawing shows.
        assertEquals("com.codename1.ui.Label", drawn(written[1], "Quiet", 15));
        assertEquals(Mine.class.getName(), drawn(written[1], "Mine", 15));
        assertEquals("-", drawn(written[1], "Painted", 15));
        // One radius and another, one gradient and another: the same type, colour and size.
        String[] borders = {drawn(written[1], "Off", 11), drawn(written[1], "Rounder", 11)};
        assertTrue(borders[0].length() > 1 && borders[1].length() > 1 && !borders[0].equals(borders[1]), written[1]);
        String[] backgrounds = {drawn(written[1], "Off", 12), drawn(written[1], "Rounder", 12)};
        assertTrue("-".equals(backgrounds[0]) && backgrounds[1].length() > 1, written[1]);
        assertFalse(written[1].contains("s3cret"), "the field does not show it either: " + written[1]);
        assertTrue(written[1].contains("\t********\n"), written[1]);
        assertFalse(written[1].contains("Hint"), "nobody sees the hint of a field with text: " + written[1]);
        String time = "\nTIME\t\\d{13}\n";
        assertTrue(java.util.regex.Pattern.compile(time).matcher(written[0]).find(), written[0]);
        assertEquals(written[1], written[0].replaceFirst(time, "\n"));
    }

    /// A field of the S line under the component that says `text`.
    private static String drawn(String model, String text, int field) {
        int at = model.indexOf('\n', model.indexOf("\t" + text + "\n") + 1);
        return model.substring(at + 1, model.indexOf('\n', at + 1)).split("\t")[field];
    }

    private static final class Mine extends Label {
        Mine() {
            super("Mine");
        }

        @Override
        public void paint(Graphics g) {
            super.paint(g);
            g.fillRect(getX(), getY(), 2, 2);
        }
    }

    /// Something for every field to say.
    private static Form form() {
        Form f = new Form("Writers", new BorderLayout());
        Container row = new Container(BoxLayout.x());
        row.setScrollableX(true);
        Label icon = new Label("Tab\there", Image.createImage(12, 10, 0xff336699));
        icon.setName("icon");
        icon.getAllStyles().setBgTransparency(128);
        icon.getAllStyles().setBgColor(0x00ff00);
        icon.getAllStyles().setTextDecoration(com.codename1.ui.plaf.Style.TEXT_DECORATION_UNDERLINE);
        row.add(icon);
        Button off = new Button("Off");
        off.setEnabled(false);
        off.getAllStyles().setBorder(RoundRectBorder.create().cornerRadius(2));
        off.getAllStyles().setPadding(1, 2, 3, 4);
        row.add(off);
        Button rounder = new Button("Rounder");
        rounder.getAllStyles().setBorder(RoundRectBorder.create().cornerRadius(4));
        rounder.getAllStyles().setBackgroundType(com.codename1.ui.plaf.Style.BACKGROUND_GRADIENT_LINEAR_VERTICAL);
        rounder.getAllStyles().setBackgroundGradientStartColor(0xff0000);
        rounder.getAllStyles().setBackgroundGradientEndColor(0x0000ff);
        row.add(rounder);
        CheckBox on = new CheckBox("On");
        on.setSelected(true);
        on.getAllStyles().setBorder(Border.createLineBorder(1, 0xff0000));
        on.getAllStyles().setMargin(4, 3, 2, 1);
        row.add(on);
        Label glyph = new Label("Glyph");
        com.codename1.ui.FontImage.setMaterialIcon(glyph, com.codename1.ui.FontImage.MATERIAL_ALARM);
        row.add(glyph);
        com.codename1.ui.Slider volume = new com.codename1.ui.Slider();
        volume.setProgress(40);
        row.add(volume);
        com.codename1.components.Switch news = new com.codename1.components.Switch();
        news.setValue(true);
        row.add(news);
        Label hidden = new Label("Hidden");
        hidden.setVisible(false);
        row.add(hidden);
        // collapsed where it stands, which is not shown either
        Label collapsed = new Label("Collapsed");
        collapsed.setHidden(true);
        row.add(collapsed);
        row.add(new TextField("", "Your\tname"));
        row.add(new TextField("s3cret", "Password", 10, com.codename1.ui.TextArea.PASSWORD));
        row.add(new TextField("", "PIN", 10, com.codename1.ui.TextArea.PASSWORD | com.codename1.ui.TextArea.NUMERIC));
        Label quiet = new Label("Quiet") {
            @Override
            public void longPointerPress(int x, int y) {
                setText("Pressed");
            }
        };
        quiet.setName("two\nlines");
        row.add(quiet);
        row.add(new Mine());
        Label painted = new Label("Painted");
        painted.getUnselectedStyle().setBgPainter(new Painter() {
            @Override
            public void paint(Graphics g, Rectangle rect) {
                g.fillRect(rect.getX(), rect.getY(), 2, 2);
            }
        });
        row.add(painted);
        f.add(BorderLayout.CENTER, new com.codename1.components.ImageViewer(Image.createImage(9, 8, 0xff993366)));
        f.add(BorderLayout.NORTH, row);
        Component field = new TextField("text\nmore", "Hint");
        field.getAllStyles().setBorder(Border.createEmpty());
        f.add(BorderLayout.SOUTH, field);
        f.setWidth(400);
        f.setHeight(600);
        f.layoutContainer();
        return f;
    }
}
