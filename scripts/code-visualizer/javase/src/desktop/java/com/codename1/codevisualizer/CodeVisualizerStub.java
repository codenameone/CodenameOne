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

import com.codename1.impl.javase.JavaSEPort;
import com.codename1.ui.Display;

import java.awt.Toolkit;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

/// Starts the visualizer on the JavaSE port.
///
/// What to index comes from the binding file `cn1:visualize` writes, named by the
/// `codevisualizer.input` property: raw `key=value` lines, `root` (required) and `base`.
/// Without one, `codevisualizer.root` and `codevisualizer.base` are read, then the
/// current directory.
///
/// The assistant tools are always served: on `codevisualizer.mcp.port` when it is set,
/// else on 8766, or on a free port when 8766 is taken. The port is written to
/// `target/cn1-visualizer.port` under the indexed root (`build/` in a Gradle project),
/// where the skill's `Sim.java --visualizer` reads it, and removed when the window closes.
public final class CodeVisualizerStub implements Runnable {
    static final String APP_DISPLAY_NAME = "Codename One Code Visualizer";
    private static final String APP_STORAGE_NAME = "CodenameOneCodeVisualizer";
    private static JFrame frame;

    /// The port an assistant reaches the visualizer on when none is asked for.
    static final int DEFAULT_MCP_PORT = 8766;

    public static void main(String[] args) throws IOException {
        String root = System.getProperty("codevisualizer.root");
        String base = System.getProperty("codevisualizer.base");
        String input = System.getProperty("codevisualizer.input");
        if (input != null && input.length() > 0) {
            for (String line : Files.readAllLines(new File(input).toPath(), StandardCharsets.UTF_8)) {
                int eq = line.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String key = line.substring(0, eq).trim();
                String value = line.substring(eq + 1);
                if ("root".equals(key)) {
                    root = value;
                } else if ("base".equals(key)) {
                    base = value;
                }
            }
        }
        if (root == null || root.length() == 0) {
            root = new File(".").getAbsolutePath();
        }
        CodeVisualizer.setService(new LocalModelService(root, base));

        System.setProperty("apple.awt.application.name", APP_DISPLAY_NAME);
        System.setProperty("com.apple.mrj.application.apple.menu.about.name", APP_DISPLAY_NAME);
        System.setProperty("sun.awt.application.name", APP_DISPLAY_NAME);
        System.setProperty("sun.awt.X11.XWMClass", APP_STORAGE_NAME);
        if (System.getProperty("codename1.arg.desktop.themeMode") == null) {
            // The platform's own look (Aqua, Fluent, Adwaita), light and dark.
            System.setProperty("codename1.arg.desktop.themeMode", "native");
        }
        JavaSEPort.setNativeTheme("/NativeTheme.res");
        JavaSEPort.blockMonitors();
        JavaSEPort.setAppHomeDir("." + APP_STORAGE_NAME);
        JavaSEPort.setExposeFilesystem(true);
        JavaSEPort.setTablet(true);
        JavaSEPort.setUseNativeInput(true);
        JavaSEPort.setShowEDTViolationStacks(false);
        JavaSEPort.setShowEDTWarnings(false);
        JavaSEPort.setDesktopTitleBarMode("native");
        JavaSEPort.setDesktopInteractiveScrollbars(true);
        // No setFontFaces: the desktop native theme picks the platform's own face (Segoe UI
        // Variable, SF or Cantarell). Arial was pinned here, and on a Mac the whole window was
        // set in it beside a native menu bar.
        // The size still has to be stated. Left alone, the port's default font -- what any
        // component with no font of its own is drawn in -- stays at an unscaled 11 pixels,
        // half the intended height on a 2x display: the code editor and every unstyled label
        // in the GUI Builder's preview came out as specks. setFontSize keeps the face that
        // setNativeTheme chose above.
        double fontScale = JavaSEPort.getRetinaScale() > 1.5 ? JavaSEPort.getRetinaScale() : 1;
        JavaSEPort.setFontSize((int) (15 * fontScale), (int) (11 * fontScale), (int) (19 * fontScale));
        frame = new JFrame(APP_DISPLAY_NAME);
        JavaSEPort.setDefaultPixelMilliRatio(Toolkit.getDefaultToolkit().getScreenResolution() / 25.4
                * JavaSEPort.getRetinaScale());
        Display.init(frame.getContentPane());
        Display.getInstance().setProperty("AppName", APP_DISPLAY_NAME);
        String asked = System.getProperty("codevisualizer.mcp.port");
        int port = -1;
        if (asked != null && asked.trim().length() > 0) {
            try {
                port = Integer.parseInt(asked.trim());
            } catch (NumberFormatException e) {
                System.err.println("codevisualizer.mcp.port is not a number: " + asked + "; choosing one");
            }
        }
        if (port <= 0) {
            port = choosePort();
        }
        Display.getInstance().setProperty("codevisualizer.mcp.port", String.valueOf(port));
        publishPort(new File(root), port);
        SwingUtilities.invokeLater(new CodeVisualizerStub());
    }

    private static int choosePort() throws IOException {
        if (isFree(DEFAULT_MCP_PORT)) {
            return DEFAULT_MCP_PORT;
        }
        try (java.net.ServerSocket s = new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            return s.getLocalPort();
        }
    }

    private static boolean isFree(int port) {
        try (java.net.ServerSocket s = new java.net.ServerSocket(port, 1, java.net.InetAddress.getLoopbackAddress())) {
            return true;
        } catch (IOException taken) {
            return false;
        }
    }

    /// Writes the port where an assistant in the project finds it. A project with a
    /// Gradle build and no Maven one keeps its output in `build/`.
    private static void publishPort(File root, int port) {
        boolean gradle = !new File(root, "pom.xml").isFile()
                && (new File(root, "build.gradle").isFile() || new File(root, "build.gradle.kts").isFile());
        final String written = port + "\n";
        final File file = new File(new File(root, gradle ? "build" : "target"), "cn1-visualizer.port");
        try {
            Files.createDirectories(file.getParentFile().toPath());
            Files.write(file.toPath(), written.getBytes(StandardCharsets.US_ASCII));
        } catch (IOException e) {
            System.err.println("Could not write " + file + ": " + e);
            return;
        }
        Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
            @Override
            public void run() {
                // A second window on the same root may have written its own port since.
                try {
                    if (written.equals(new String(Files.readAllBytes(file.toPath()), StandardCharsets.US_ASCII))) {
                        Files.delete(file.toPath());
                    }
                } catch (IOException gone) {
                    // Already removed.
                }
            }
        }, "cn1-visualizer-port-file"));
    }

    @Override
    public void run() {
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setLocationByPlatform(true);
        frame.getContentPane().setPreferredSize(new java.awt.Dimension(1440, 900));
        frame.pack();
        frame.setVisible(true);
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                CodeVisualizer app = new CodeVisualizer();
                app.init(this);
                app.start();
            }
        });
    }
}
