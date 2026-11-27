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
import com.codename1.art.SvgWriter;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.JPanel;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// The proof that the importer works on forms whose answer is known.
///
/// Each GUI Builder demo form is built, laid out on a phone screen, exported to SVG with
/// every layer renamed to what a design tool would call it, read back through the SVG reader
/// and imported. The import is then compared with the form it came from: did each component
/// come back as the right kind of component, in the right place, and does the result look
/// like the design?
class RoundTripTest {
    static final Path DEMO = Paths.get("../../scripts/guibuilder/demo-project/src/main/guibuilder/com/example");

    @BeforeAll
    static void init() {
        if (!com.codename1.ui.Display.isInitialized()) {
            com.codename1.ui.Display.init(new JPanel());
        }
    }

    static final class Result {
        String name;
        int originals;
        int rolesRight;
        int placed;
        Fidelity fidelity;
        ImportSession session;
        List<String> misses = new ArrayList<String>();
    }

    static Result roundTrip(Path gui) throws Exception {
        GuiForms forms = new GuiForms();
        Container screen = forms.build(gui);
        double dp = Fidelity.dpPixels();
        int w = (int) Math.round(390 * dp);
        int h = (int) Math.round(844 * dp);
        GuiForms.layout(screen, w, h);
        FormExporter ex = new FormExporter();
        ex.setStripNames(true);
        ArtDocument design = ex.export(screen);
        ByteArrayOutputStream svg = new ByteArrayOutputStream();
        SvgWriter.write(design, svg);
        if (System.getProperty("designimport.svgdump") != null) {
            Files.write(Paths.get(System.getProperty("designimport.svgdump")), svg.toByteArray());
        }
        ArtDocument back = ArtFormats.read(svg.toByteArray());
        String name = gui.getFileName().toString().replace(".gui", "");
        ImportSession s = new ImportSession(back, name + ".svg");
        s.className = name;
        s.designScale = dp;
        Pipeline.run(s);
        Result r = new Result();
        r.name = name;
        r.session = s;
        ImportSession.Variant v = s.primary();
        List<DNode> leaves = new ArrayList<DNode>();
        collect(v.root, leaves);
        if (name.equals(System.getProperty("designimport.debug"))) {
            for (Map.Entry<String, Component> e : forms.byName.entrySet()) {
                Component c = e.getValue();
                System.out.println("ORIG " + e.getKey() + " " + c.getAbsoluteX() + "," + c.getAbsoluteY() + " " + c.getWidth()
                        + "x" + c.getHeight());
            }
            System.out.println("origin " + v.originX + "," + v.originY + " size " + v.width + "x" + v.height);
            debugTree(v.root, "");
        }
        for (Map.Entry<String, Component> e : forms.byName.entrySet()) {
            String type = forms.types.get(e.getKey());
            DNode.Role want = expected(type);
            if (want == null) {
                continue;
            }
            Component c = e.getValue();
            if (c.getWidth() <= 0 || c.getHeight() <= 0) {
                // Laid out off screen (an overflowing row): nothing of it is in the design.
                continue;
            }
            r.originals++;
            DNode best = null;
            double bestIou = 0;
            for (int i = 0; i < leaves.size(); i++) {
                DNode n = leaves.get(i);
                int cx = c.getAbsoluteX() - screen.getAbsoluteX();
                int cy = c.getAbsoluteY() - screen.getAbsoluteY();
                double iou = Fidelity.iou(cx, cy, c.getWidth(), c.getHeight(), n.x, n.y, n.w, n.h);
                if (want == DNode.Role.LABEL || want == DNode.Role.CHECKBOX) {
                    // A label component is as wide as its column; the design only has its text.
                    // Inside the component is the right place for it.
                    double ix = Math.max(0, Math.min(cx + c.getWidth(), n.right()) - Math.max(cx, n.x));
                    double iy = Math.max(0, Math.min(cy + c.getHeight(), n.bottom()) - Math.max(cy, n.y));
                    double inside = ix * iy / Math.max(1, n.w * n.h);
                    if (inside > 0.8 && n.h >= c.getHeight() * 0.25) {
                        iou = Math.max(iou, inside * 0.9);
                    }
                }
                if (iou > bestIou) {
                    bestIou = iou;
                    best = n;
                }
            }
            if (best != null && bestIou >= 0.4) {
                r.placed++;
                if (best.role == want) {
                    r.rolesRight++;
                } else {
                    r.misses.add(e.getKey() + ": " + type + " came back as " + best.role + " (" + best.reason + ")");
                }
            } else {
                r.misses.add(e.getKey() + ": " + type + " not found (best overlap " + Math.round(bestIou * 100) + "%)");
            }
        }
        Preview p = Preview.build(s, v.width / s.getEffectiveScale());
        r.fidelity = Fidelity.measure(s, p);
        assertNull(p.cssError, name + ": generated CSS does not compile");
        GeneratedCompiles.check(name, s.code);
        return r;
    }

    static void debugTree(DNode n, String ind) {
        System.out.println("NODE " + ind + n.role + " '" + n.name + "' " + Math.round(n.x) + "," + Math.round(n.y) + " "
                + Math.round(n.w) + "x" + Math.round(n.h) + " " + n.layout + (n.rasterize ? " raster" : "")
                + " (" + n.reason + ")");
        for (int i = 0; i < n.children.size(); i++) {
            debugTree(n.children.get(i), ind + "  ");
        }
    }

    private static void collect(DNode n, List<DNode> out) {
        for (int i = 0; i < n.children.size(); i++) {
            DNode c = n.children.get(i);
            if (c.role == DNode.Role.BUTTON || c.role == DNode.Role.TEXT_FIELD || c.role == DNode.Role.CHECKBOX
                    || c.role == DNode.Role.LABEL || c.role == DNode.Role.SWITCH || c.role == DNode.Role.LIST_ITEM) {
                out.add(c);
                if (c.role == DNode.Role.LABEL) {
                    continue;
                }
            }
            collect(c, out);
        }
    }

    static DNode.Role expected(String type) {
        if ("Button".equals(type)) {
            return DNode.Role.BUTTON;
        }
        if ("TextField".equals(type)) {
            return DNode.Role.TEXT_FIELD;
        }
        if ("CheckBox".equals(type)) {
            return DNode.Role.CHECKBOX;
        }
        if ("Label".equals(type) || "SpanLabel".equals(type)) {
            return DNode.Role.LABEL;
        }
        return null;
    }

    static List<Path> demoForms() throws Exception {
        List<Path> out = new ArrayList<Path>();
        DirectoryStream<Path> ds = Files.newDirectoryStream(DEMO, "*.gui");
        try {
            for (Path p : ds) {
                out.add(p);
            }
        } finally {
            ds.close();
        }
        java.util.Collections.sort(out);
        return out;
    }

    @Test
    void everyDemoFormRoundTrips() throws Exception {
        List<Path> forms = demoForms();
        assertTrue(forms.size() >= 12, "expected the GUI Builder demo forms at " + DEMO.toAbsolutePath());
        int originals = 0;
        int right = 0;
        int placed = 0;
        double layout = 0;
        double pixels = 0;
        StringBuilder report = new StringBuilder();
        String only = System.getProperty("designimport.only");
        for (Path f : forms) {
            if (only != null && !f.getFileName().toString().startsWith(only)) {
                continue;
            }
            Result r = roundTrip(f);
            originals += r.originals;
            right += r.rolesRight;
            placed += r.placed;
            layout += r.fidelity.layout;
            pixels += r.fidelity.pixels;
            report.append(String.format("%-24s roles %2d/%2d placed %2d  layout %.2f  pixels %.2f  issues %d%n", r.name,
                    r.rolesRight, r.originals, r.placed, r.fidelity.layout, r.fidelity.pixels, r.session.getIssues().size()));
            for (String m : r.misses) {
                report.append("    ").append(m).append('\n');
            }
        }
        System.out.println(report);
        double roleRate = right / (double) originals;
        double placedRate = placed / (double) originals;
        System.out.println("roles " + right + "/" + originals + " placed " + placed + " layout "
                + layout / forms.size() + " pixels " + pixels / forms.size());
        assertTrue(placedRate >= 0.9, "components placed: " + placedRate + "\n" + report);
        assertTrue(roleRate >= 0.9, "roles recovered: " + roleRate + "\n" + report);
        // Ratchets set just under what the importer measures today (roles 71/74, layout 0.61,
        // pixels 0.80 over the twelve forms): raise them as it improves, never lower them.
        assertTrue(layout / forms.size() >= 0.55, "layout overlap\n" + report);
        assertTrue(pixels / forms.size() >= 0.75, "pixel similarity\n" + report);
    }
}
