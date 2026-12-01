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

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JPanel;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Converts every frame of a set of designs, compares each conversion's pixels with the
/// design's own render and ranks the frames worst first, so work goes where the import
/// differs most from the design.
///
/// By default it runs over the Sketch documents in the developer guide. Point it at any other
/// files with `-Ddesignimport.rank=a.sketch,b.fig`; the report, and the design and the
/// conversion side by side for the worst frames, are written to `target/conversion-rank`
/// (or `-Ddesignimport.rank.out`).
class ConversionRankTest {
    private static final int SHOWN = 12;

    @BeforeAll
    static void init() {
        if (!com.codename1.ui.Display.isInitialized()) {
            com.codename1.ui.Display.init(new JPanel());
        }
    }

    private static Map<String, Object> args(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private static final class Row {
        String design;
        String frame;
        double pixels;
        double layout;
        File designPng;
        File previewPng;
    }

    @Test
    void everyFrameConvertsAndTheWorstAreReported() throws Exception {
        List<File> designs = new ArrayList<File>();
        String given = System.getProperty("designimport.rank");
        if (given != null && given.trim().length() > 0) {
            for (String p : given.split(",")) {
                designs.add(new File(p.trim()).getAbsoluteFile());
            }
        } else {
            File[] docs = new File("../../docs/developer-guide/sketch").getAbsoluteFile().listFiles();
            assertNotNull(docs, "the developer guide's Sketch documents");
            for (File f : docs) {
                if (f.getName().endsWith(".sketch")) {
                    designs.add(f);
                }
            }
        }
        File out = new File(System.getProperty("designimport.rank.out", "target/conversion-rank")).getAbsoluteFile();
        File shots = new File(out, "frames");
        assertTrue(shots.isDirectory() || shots.mkdirs(), String.valueOf(shots));

        List<Row> rows = new ArrayList<Row>();
        DesignImportMcpTools tools = new DesignImportMcpTools(new DesignImportService());
        for (File design : designs) {
            Map<String, Object> opened = tools.invokeOnEdt("open", args("path", design.getPath()));
            assertEquals(Boolean.TRUE, opened.get("success"), design + ": " + opened.get("error"));
            List<?> frames = (List<?>) opened.get("frames");
            for (Object o : frames) {
                Map<?, ?> fr = (Map<?, ?>) o;
                String id = String.valueOf(fr.get("id"));
                Map<String, Object> v = args("scope", id, "kind", "phone");
                List<Object> variants = new ArrayList<Object>();
                variants.add(v);
                assertEquals(Boolean.TRUE, tools.invokeOnEdt("options", args("set", args("variants", variants))).get("success"));
                Map<String, Object> run = tools.invokeOnEdt("run", args());
                assertEquals(Boolean.TRUE, run.get("success"), design.getName() + " / " + fr.get("name") + ": " + run.get("error"));
                Row r = new Row();
                r.design = design.getName();
                r.frame = String.valueOf(fr.get("name"));
                String stem = rows.size() + "-" + safe(r.frame);
                r.designPng = new File(shots, stem + "-design.png");
                r.previewPng = new File(shots, stem + "-import.png");
                Map<String, Object> shot = tools.invokeOnEdt("preview", args("path", r.previewPng.getPath(),
                        "designPath", r.designPng.getPath()));
                assertEquals(Boolean.TRUE, shot.get("success"), r.frame + ": " + shot.get("error"));
                Map<?, ?> fid = (Map<?, ?>) tools.invokeOnEdt("score", args()).get("fidelity");
                assertNotNull(fid, r.frame);
                r.pixels = ((Number) fid.get("pixelSimilarity")).doubleValue();
                r.layout = ((Number) fid.get("layoutOverlap")).doubleValue();
                rows.add(r);
            }
        }
        assertFalse(rows.isEmpty(), "no frames in " + designs);
        Collections.sort(rows, (a, b) -> Double.compare(a.pixels, b.pixels));
        double mean = 0;
        for (Row r : rows) {
            mean += r.pixels;
        }
        mean /= rows.size();
        Writer w = new OutputStreamWriter(new FileOutputStream(new File(out, "report.md")), "UTF-8");
        try {
            w.write("# Conversion ranking\n\n" + rows.size() + " frames, mean pixel similarity "
                    + round(mean) + ". Worst first.\n\n| # | Design | Frame | Pixels | Layout | Images |\n|---|---|---|---|---|---|\n");
            for (int i = 0; i < rows.size(); i++) {
                Row r = rows.get(i);
                String images = i < SHOWN ? "frames/" + r.designPng.getName() + " vs frames/" + r.previewPng.getName() : "";
                w.write("| " + (i + 1) + " | " + r.design + " | " + r.frame + " | " + round(r.pixels) + " | "
                        + round(r.layout) + " | " + images + " |\n");
                if (i >= SHOWN) {
                    // Only the worst are kept on disk: the rest would be thousands of files for a kit.
                    r.designPng.delete();
                    r.previewPng.delete();
                }
            }
        } finally {
            w.close();
        }
        System.out.println("conversion ranking: " + new File(out, "report.md") + " (mean " + round(mean) + ")");
        if (given == null) {
            // The guide's documents are ours and their conversions are known; a drop here is a
            // regression in the import, not in a third-party file.
            assertTrue(mean > 0.5, "mean pixel similarity " + mean);
        }
    }

    private static String round(double d) {
        return String.valueOf(Math.round(d * 1000) / 1000.0);
    }

    private static String safe(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length() && b.length() < 40; i++) {
            char c = s.charAt(i);
            b.append(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' ? c : '_');
        }
        return b.toString();
    }
}
