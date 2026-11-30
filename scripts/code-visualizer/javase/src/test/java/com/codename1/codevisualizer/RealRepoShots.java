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
package com.codename1.codevisualizer;

import com.codename1.mcp.MCP;
import com.codename1.ui.Display;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import javax.swing.JPanel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Screenshots of a real repository, for a person to look at: run by hand with
/// `-Dtest=RealRepoShots -Dcv.realRepo=/path/to/repo [-Dcv.realBase=master]
/// [-Dcv.realViews=graph;file:PATH;...]`. Skipped otherwise, so the build never
/// depends on a checkout being present. Images land in `target/real-screens`.
class RealRepoShots {
    private static int requestId;

    @Test
    void shoot() throws Exception {
        String repo = System.getProperty("cv.realRepo");
        assumeTrue(repo != null && repo.length() > 0, "set cv.realRepo to run");
        String base = System.getProperty("cv.realBase", "master");
        System.setProperty("codename1.arg.desktop.themeMode", "native");
        com.codename1.impl.javase.JavaSEPort.setNativeTheme("/NativeTheme.res");
        CodeVisualizer.setService(new LocalModelService(repo, base));
        if (!Display.isInitialized()) {
            Display.init(new JPanel());
        }
        Display.getInstance().callSeriallyAndWait(() -> {
            // The first-launch tour would cover every view these tests drive and shoot.
            com.codename1.io.Preferences.set("cv.tourShown", true);
            app = new CodeVisualizer();
            app.init(null);
            app.start();
        });
        waitFor("summary", 600000);
        Thread.sleep(1500);
        shot("home");
        if (Boolean.getBoolean("cv.dumpGraph")) {
            Display.getInstance().callSeriallyAndWait(() -> dump(app().getCurrentCenter()));
        }
        // The shot resizes the form, which queues a refit; paint again once it has run.
        Thread.sleep(500);
        shot("home");
        String views = System.getProperty("cv.realViews", "");
        int n = 0;
        for (String v : views.split(";")) {
            if (v.trim().length() == 0) {
                continue;
            }
            int colon = v.indexOf(':');
            String view = colon < 0 ? v.trim() : v.substring(0, colon).trim();
            String target = colon < 0 ? "" : v.substring(colon + 1).trim();
            String r = callRaw("visualizer_show", "{\"view\":\"" + view + "\",\"target\":\"" + target + "\"}");
            System.out.println("[real] " + v + " -> " + r.substring(0, Math.min(300, r.length())));
            Thread.sleep(1500);
            shot((++n) + "-" + view + "-" + target.replaceAll("[^A-Za-z0-9.]+", "_"));
        }
        int k = 0;
        for (String select : System.getProperty("cv.select", "").split(";")) {
            if (select.trim().length() == 0) {
                continue;
            }
            if (select.trim().startsWith("commit=")) {
                String sha = select.trim().substring(7);
                Display.getInstance().callSeriallyAndWait(() -> app().focusOn("all".equals(sha) ? null : sha));
            } else if (select.trim().startsWith("view=")) {
                callRaw("visualizer_show", "{\"view\":\"" + select.trim().substring(5) + "\"}");
            } else if (select.trim().startsWith("dark=")) {
                boolean dark = Boolean.parseBoolean(select.trim().substring(5));
                Display.getInstance().callSeriallyAndWait(() -> app().setDark(dark));
            } else {
                Display.getInstance().callSeriallyAndWait(() -> selectIn(app().getCurrentCenter(), select.trim()));
            }
            Thread.sleep(Long.getLong("cv.wait", 4000));
            if (k == 0) {
                for (String u : new String[]{"VizPanelTitle", "VizCommitSubject", "VizDetailText", "VizCardTitle"}) {
                    com.codename1.ui.plaf.Style st = com.codename1.ui.plaf.UIManager.getInstance().getComponentStyle(u);
                    System.out.println("[uiid] " + u + " " + st.getFont().getHeight() + " ttf=" + st.getFont().isTTFNativeFont());
                }
                Display.getInstance().callSeriallyAndWait(() -> fonts(app().getCurrentCenter()));
            }
            shot("selected-" + (++k));
        }
    }

    private static CodeVisualizer app;

    private static CodeVisualizer app() {
        return app;
    }

    private static void selectIn(com.codename1.ui.Component c, String id) {
        if (c instanceof com.codename1.ui.graph.NodeGraph) {
            com.codename1.ui.graph.NodeGraph g = (com.codename1.ui.graph.NodeGraph) c;
            if (id.startsWith("hover:") && edgeById(g, id.substring(6)) != null) {
                com.codename1.graph.GraphEdge e = edgeById(g, id.substring(6));
                for (int y = 0; y < g.getHeight(); y += 3) {
                    for (int x = 0; x < g.getWidth(); x += 3) {
                        if (g.edgeAt(x, y) == e && g.nodeAt(x, y) == null) {
                            g.hoverAt(x, y);
                            return;
                        }
                    }
                }
            } else if (id.indexOf('>') > 0 && edgeById(g, id) != null) {
                g.selectEdge(edgeById(g, id));
            } else if (g.getModel().getNode(id) != null) {
                g.select(g.getModel().getNode(id));
            }
        } else if (c instanceof com.codename1.ui.Container) {
            for (int i = 0; i < ((com.codename1.ui.Container) c).getComponentCount(); i++) {
                selectIn(((com.codename1.ui.Container) c).getComponentAt(i), id);
            }
        }
    }

    private static void fonts(com.codename1.ui.Component c) {
        if (c instanceof com.codename1.ui.Label || c instanceof com.codename1.ui.TextArea) {
            System.out.println("[font] " + c.getUIID() + " " + c.getStyle().getFont().getHeight() + " "
                    + c.getUnselectedStyle().getFont().getHeight());
        }
        if (c instanceof com.codename1.ui.Container) {
            for (int i = 0; i < ((com.codename1.ui.Container) c).getComponentCount(); i++) {
                fonts(((com.codename1.ui.Container) c).getComponentAt(i));
            }
        }
    }

    private static void dump(com.codename1.ui.Component c) {
        if (c instanceof com.codename1.ui.graph.NodeGraph) {
            com.codename1.ui.graph.NodeGraph g = (com.codename1.ui.graph.NodeGraph) c;
            System.out.println("[graph] size " + g.getWidth() + "x" + g.getHeight() + " zoom " + g.getZoom()
                    + " view " + g.getViewX());
            for (com.codename1.graph.GraphNode n : g.getModel().getNodes()) {
                System.out.println("[graph] " + n.getId() + " " + n.getX() + "," + n.getY());
            }
        } else if (c instanceof com.codename1.ui.Container) {
            for (int i = 0; i < ((com.codename1.ui.Container) c).getComponentCount(); i++) {
                dump(((com.codename1.ui.Container) c).getComponentAt(i));
            }
        }
    }

    private static void shot(String name) throws Exception {
        Path dir = new File("target/real-screens").toPath();
        Files.createDirectories(dir);
        final String file = dir.resolve(name + ".png").toString();
        Display.getInstance().callSeriallyAndWait(() -> {
            com.codename1.ui.Form f = Display.getInstance().getCurrent();
            f.setSize(new com.codename1.ui.geom.Dimension(1800, 1100));
            f.layoutContainer();
            f.revalidate();
            com.codename1.ui.Image img = com.codename1.ui.Image.createImage(1800, 1100, 0xff000000);
            f.paintComponent(img.getGraphics(), true);
            try (java.io.OutputStream o = new java.io.FileOutputStream(file)) {
                com.codename1.ui.util.ImageIO.getImageIO().save(img, o, com.codename1.ui.util.ImageIO.FORMAT_PNG, 1f);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static void waitFor(String view, long ms) throws Exception {
        long deadline = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < deadline) {
            Map<String, Object> s = Data.parse(callRaw("visualizer_state", "{}"));
            if (view.equals(s.get("view"))) {
                return;
            }
            Thread.sleep(250);
        }
    }

    private static String callRaw(String tool, String args) {
        String response = MCP.getServer().handleMessage("{\"jsonrpc\":\"2.0\",\"id\":" + (++requestId)
                + ",\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool + "\",\"arguments\":" + args + "}}");
        Map<String, Object> result = Data.map(Data.parse(response), "result");
        if (result == null) {
            return response;
        }
        return Data.s(Data.maps(result, "content").get(0), "text", "{}");
    }

    private static com.codename1.graph.GraphEdge edgeById(com.codename1.ui.graph.NodeGraph g, String id) {
        for (com.codename1.graph.GraphEdge e : g.getModel().getEdges()) {
            if (id.equals(e.getId())) {
                return e;
            }
        }
        return null;
    }
}
