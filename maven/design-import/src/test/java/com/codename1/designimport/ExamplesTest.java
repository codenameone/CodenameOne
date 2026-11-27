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

import com.codename1.art.ArtDocument;
import com.codename1.art.ArtFormats;
import com.codename1.art.ArtNode;
import com.codename1.art.GroupNode;
import com.codename1.art.Matrix;
import com.codename1.art.PsdWriter;
import com.codename1.art.ShapeNode;
import com.codename1.art.SolidPaint;
import com.codename1.art.SvgWriter;
import com.codename1.art.TextNode;
import com.codename1.ui.Container;
import com.codename1.ui.Image;
import com.codename1.ui.geom.GeneralPath;
import com.codename1.ui.util.ImageIO;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import javax.swing.JPanel;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// The before/after gallery in `scripts/designimport/examples`, and the cases it exists to
/// show: a PSD round trip (raster stress case), phone and tablet frames that become one
/// adaptive form, and a screen inside a device skin.
///
/// Run with `-Ddesignimport.examples=examples` (through `-DargLine`) to rewrite the gallery;
/// without it the same imports run and are asserted, and nothing is written.
class ExamplesTest {
    static final int PHONE_W = 390;
    static final int PHONE_H = 844;
    static final int TABLET_W = 820;
    static final int TABLET_H = 1180;

    @BeforeAll
    static void init() {
        if (!com.codename1.ui.Display.isInitialized()) {
            com.codename1.ui.Display.init(new JPanel());
        }
    }

    static File out(String sub) {
        String dir = System.getProperty("designimport.examples");
        if (dir == null) {
            return null;
        }
        File f = new File(dir, sub);
        f.mkdirs();
        return f;
    }

    /// One form, laid out at a size and exported with generic layer names.
    static ArtDocument export(Path gui, int wDp, int hDp) throws Exception {
        GuiForms forms = new GuiForms();
        Container screen = forms.build(gui);
        double dp = Fidelity.dpPixels();
        GuiForms.layout(screen, (int) Math.round(wDp * dp), (int) Math.round(hDp * dp));
        FormExporter ex = new FormExporter();
        ex.setStripNames(true);
        return ex.export(screen);
    }

    static ImportSession importBytes(byte[] data, String sourceName, String className) throws Exception {
        ImportSession s = new ImportSession(ArtFormats.read(data), sourceName);
        s.className = className;
        s.designScale = Fidelity.dpPixels();
        Pipeline.run(s);
        return s;
    }

    /// Writes before.png, after.png, the generated sources and a line for the index.
    static String record(File dir, ImportSession s, String title) throws Exception {
        ImportSession.Variant v = s.primary();
        Preview p = Preview.build(s, v.width / s.getEffectiveScale());
        assertNull(p.cssError, title);
        GeneratedCompiles.check(title, s.getCode());
        Fidelity f = Fidelity.measure(s, p);
        if (dir != null) {
            int[] size = Fidelity.size(s, v);
            png(Preview.designImage(s, v, size[0], size[1]), new File(dir, "before.png"));
            png(p.snapshot(size[0], size[1]), new File(dir, "after.png"));
            GeneratedCode c = s.getCode();
            write(new File(dir, c.className + "Base.java"), c.baseSource);
            write(new File(dir, c.className + ".css"), c.css);
            write(new File(dir, c.className + "Test.java"), c.testSource);
            StringBuilder issues = new StringBuilder();
            for (Issue i : s.getIssues()) {
                issues.append("- **").append(i.severity).append("** (").append(i.stage).append(") ").append(i.message)
                        .append('\n');
            }
            write(new File(dir, "issues.md"), "# " + title + "\n\n" + (issues.length() == 0 ? "No issues.\n" : issues));
        }
        return String.format(Locale.ROOT, "| %s | %d | %.2f | %.2f | %d |", title, Integer.valueOf(s.variants.size()),
                Double.valueOf(f.layout), Double.valueOf(f.pixels), Integer.valueOf(s.getIssues().size()));
    }

    static void png(Image img, File f) throws Exception {
        java.io.OutputStream o = new java.io.FileOutputStream(f);
        try {
            ImageIO.getImageIO().save(img, o, ImageIO.FORMAT_PNG, 1);
        } finally {
            o.close();
        }
    }

    static void write(File f, String text) throws Exception {
        Files.write(f.toPath(), text.getBytes("UTF-8"));
    }

    static byte[] svg(ArtDocument d) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        SvgWriter.write(d, b);
        return b.toByteArray();
    }

    @Test
    void gallery() throws Exception {
        StringBuilder index = new StringBuilder();
        index.append("| Example | Variants | Layout overlap | Pixel similarity | Issues |\n|---|---|---|---|---|\n");
        List<Path> forms = RoundTripTest.demoForms();
        // RoundTripTest already imports and scores these twelve; here they only feed the gallery.
        for (Path gui : out("") == null ? new java.util.ArrayList<Path>() : forms) {
            String name = gui.getFileName().toString().replace(".gui", "");
            byte[] svg = svg(export(gui, PHONE_W, PHONE_H));
            File dir = out("svg/" + name);
            if (dir != null) {
                Files.write(new File(dir, "design.svg").toPath(), svg);
            }
            index.append(record(dir, importBytes(svg, name + ".svg", name), "svg/" + name)).append('\n');
        }
        // The raster stress case: PSD flattens every shape and text layer to pixels, so the
        // importer sees pictures, not boxes. Reported, not held to a score.
        for (int i = 0; i < 3 && i < forms.size(); i++) {
            String name = forms.get(i).getFileName().toString().replace(".gui", "");
            byte[] psd = PsdWriter.toBytes(export(forms.get(i), PHONE_W, PHONE_H));
            ImportSession ps = importBytes(psd, name + ".psd", name);
            boolean warned = false;
            for (Issue x : ps.getIssues()) {
                warned |= "flattened".equals(x.kind);
            }
            assertTrue(warned, name + ".psd is pixels only and must say so");
            index.append(record(out("psd/" + name), ps, "psd/" + name)).append('\n');
        }
        index.append(record(out("adaptive/Login"), adaptivePair(), "adaptive/Login")).append('\n');
        index.append(record(out("skin/Login"), inSkin(), "skin/Login")).append('\n');
        File root = out("");
        if (root != null) {
            write(new File(root, "scores.md"), "# Scores\n\nGenerated by `ExamplesTest`; do not edit.\n\n" + index);
        }
        System.out.println(index);
    }

    private static Path form(String name) throws Exception {
        for (Path p : RoundTripTest.demoForms()) {
            if (p.getFileName().toString().equals(name + ".gui")) {
                return p;
            }
        }
        throw new AssertionError(name);
    }

    /// The same form laid out for a phone and a tablet, as two frames a designer names
    /// "Login / Phone" and "Login / Tablet".
    static ImportSession adaptivePair() throws Exception {
        ImportSession s = importBytes(svgOrNative(adaptiveDocument()), "login-adaptive.svg", "LoginForm");
        assertEquals(2, s.variants.size(), "the phone and tablet frames are one form: "
                + ScopeStage.candidates(s.getDocument()).size() + " " + framesOf(s) + " " + s.getStageLog());
        assertTrue(s.getCode().baseSource.indexOf("BREAKPOINT_MM") >= 0, "the form switches at a breakpoint");
        return s;
    }

    /// The login form at phone and at tablet size, side by side in one document.
    static ArtDocument adaptiveDocument() throws Exception {
        ArtDocument phone = export(form("LoginForm"), PHONE_W, PHONE_H);
        ArtDocument tablet = export(form("LoginForm"), TABLET_W, TABLET_H);
        double dp = Fidelity.dpPixels();
        ArtDocument both = new ArtDocument(Math.round((PHONE_W + TABLET_W + 100) * dp), Math.round(TABLET_H * dp));
        ArtNode p = phone.getRoot().getChildren().get(0);
        ArtNode t = tablet.getRoot().getChildren().get(0);
        p.setName("Login / Phone");
        t.setName("Login / Tablet");
        t.setTransform(Matrix.translate((PHONE_W + 100) * dp, 0));
        phone.getRoot().getChildren().remove(p);
        tablet.getRoot().getChildren().remove(t);
        both.getRoot().getChildren().add(p);
        both.getRoot().getChildren().add(t);
        return both;
    }

    private static String framesOf(ImportSession s) {
        StringBuilder sb = new StringBuilder();
        for (ScopeStage.Frame f : ScopeStage.candidates(s.getDocument())) {
            sb.append(f.toMap()).append(' ');
        }
        return sb.toString();
    }

    /// SVG has no frames, so a multi-frame document keeps its artboards in the native format.
    private static byte[] svgOrNative(ArtDocument d) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        com.codename1.art.NativeFormat.write(d, b);
        return b.toByteArray();
    }

    /// The phone screen pasted into a device mockup: a bezel drawn under it and a status bar.
    static ImportSession inSkin() throws Exception {
        ArtDocument screenDoc = export(form("LoginForm"), PHONE_W, PHONE_H);
        double dp = Fidelity.dpPixels();
        double bezel = 24 * dp;
        double w = PHONE_W * dp + bezel * 2;
        double h = PHONE_H * dp + bezel * 2;
        ArtDocument d = new ArtDocument(Math.round(w), Math.round(h));
        GroupNode device = new GroupNode();
        device.setName("iPhone mockup");
        device.setFrame(0, 0, w, h, true);
        device.setAttribute("sourceType", "artboard");
        GeneralPath body = new GeneralPath();
        body.moveTo(0, 0);
        body.lineTo(w, 0);
        body.lineTo(w, h);
        body.lineTo(0, h);
        body.closePath();
        ShapeNode skin = new ShapeNode(body);
        skin.setName("Device bezel");
        skin.getFills().add(new SolidPaint(0xff111111));
        device.getChildren().add(skin);
        GroupNode screen = (GroupNode) screenDoc.getRoot().getChildren().get(0);
        screenDoc.getRoot().getChildren().remove(screen);
        screen.setName("Screen");
        screen.setAttribute("sourceType", null);
        screen.setTransform(Matrix.translate(bezel, bezel));
        device.getChildren().add(screen);
        TextNode clock = new TextNode("9:41", (float) (12 * dp), 0xffffffff);
        clock.setName("Status bar time");
        clock.setPosition(bezel + 16 * dp, bezel - 6 * dp);
        device.getChildren().add(clock);
        d.getRoot().getChildren().add(device);
        ImportSession s = importBytes(svgOrNative(d), "login-in-skin.cn1art", "LoginForm");
        boolean skinned = false;
        for (Issue i : s.getIssues()) {
            skinned |= "device-skin".equals(i.kind);
        }
        assertTrue(skinned, "the device skin is stepped past");
        assertEquals(PHONE_W * dp, s.primary().width, 2, "the screen, not the mockup, is imported");
        return s;
    }
}
