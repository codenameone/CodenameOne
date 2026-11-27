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
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import javax.swing.JPanel;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SmokeTest {
    static void dumpTree(com.codename1.art.ArtNode n, String ind) {
        String extra = "";
        if (n instanceof com.codename1.art.GroupNode) {
            com.codename1.art.GroupNode g = (com.codename1.art.GroupNode) n;
            extra = " mask=" + (g.getMask() != null) + " clip=" + (g.getClipPath() != null) + " clipFrame=" + g.isClipToFrame();
        }
        System.out.println("TREE " + ind + n.getClass().getSimpleName() + " '" + n.getName() + "' vis=" + n.isVisible()
                + " op=" + n.getOpacity() + " b=" + java.util.Arrays.toString(n.getLocalBounds()) + extra);
        if (n instanceof com.codename1.art.GroupNode) {
            java.util.List<com.codename1.art.ArtNode> ch = ((com.codename1.art.GroupNode) n).getChildren();
            for (int i = 0; i < ch.size(); i++) {
                dumpTree(ch.get(i), ind + "  ");
            }
        }
    }

    static void dump(com.codename1.ui.Image img, File f) throws Exception {
        int[] rgb = img.getRGB();
        java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(img.getWidth(), img.getHeight(),
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, img.getWidth(), img.getHeight(), rgb, 0, img.getWidth());
        javax.imageio.ImageIO.write(b, "png", f);
    }

    @BeforeAll
    static void init() {
        if (!com.codename1.ui.Display.isInitialized()) {
            com.codename1.ui.Display.init(new JPanel());
        }
    }

    @Test
    void docsSketchFilesImport() throws Exception {
        File dir = new File("../../../docs/developer-guide/sketch");
        File[] files = dir.listFiles();
        assertNotNull(files, dir.getAbsolutePath());
        for (File f : files) {
            if (!f.getName().endsWith(".sketch")) {
                continue;
            }
            ArtDocument doc;
            InputStream in = new FileInputStream(f);
            try {
                doc = ArtFormats.read(in);
            } finally {
                in.close();
            }
            ImportSession s = new ImportSession(doc, f.getName());
            Pipeline.run(s);
            System.out.println("== " + f.getName() + " " + s.getStageLog());
            System.out.println("issues=" + s.getIssues().size());
            for (int i = 0; i < Math.min(8, s.getIssues().size()); i++) {
                System.out.println("  " + s.getIssues().get(i).toMap());
            }
            assertNotNull(s.getCode());
            assertNotNull(s.getCode().baseSource);
            Preview p = Preview.build(s, s.primary().width / s.getEffectiveScale());
            Fidelity fid = Fidelity.measure(s, p);
            System.out.println("fidelity=" + fid.toMap() + " cssError=" + p.cssError);
            assertNull(p.cssError, f.getName() + ": generated CSS does not compile");
            GeneratedCompiles.check(f.getName(), s.getCode());
            // Held-out ratchet: these files are never tuned against. Measured today the worst
            // is 0.56 layout and 0.65 pixels; raise the floors as the importer improves.
            assertTrue(fid.layout >= 0.5, f.getName() + " layout overlap " + fid.layout);
            assertTrue(fid.pixels >= 0.6, f.getName() + " pixel similarity " + fid.pixels);
            String out = System.getProperty("designimport.dump");
            if (out != null) {
                ImportSession.Variant v = s.primary();
                int w = Fidelity.size(s, v)[0];
                int h = Fidelity.size(s, v)[1];
                double k = w / v.width;
                dump(Preview.designImage(s, v, w, h), new File(out, f.getName() + ".design.png"));
                dump(p.snapshot(w, h), new File(out, f.getName() + ".built.png"));
                com.codename1.art.Raster full = com.codename1.art.ArtRenderer.render(doc, 1);
                dump(com.codename1.ui.Image.createImage(full.getPixels(), full.getWidth(), full.getHeight()),
                        new File(out, f.getName() + ".full.png"));
                dumpTree(doc.getRoot(), "");
                for (java.util.Map.Entry<String, com.codename1.ui.Component> e : p.components.entrySet()) {
                    DNode n = v.root.find(e.getKey());
                    com.codename1.ui.Component c = e.getValue();
                    System.out.println("   " + n.role + " " + n.name + " design=" + (int) (n.x * k) + "," + (int) (n.y * k) + " " + (int) (n.w * k)
                            + "x" + (int) (n.h * k) + " built=" + (c.getAbsoluteX() - p.root.getAbsoluteX()) + ","
                            + (c.getAbsoluteY() - p.root.getAbsoluteY()) + " " + c.getWidth() + "x" + c.getHeight());
                }
                System.out.println(s.getCode().css);
            }
        }
    }
}
