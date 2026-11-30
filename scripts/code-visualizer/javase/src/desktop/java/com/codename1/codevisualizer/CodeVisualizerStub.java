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
public final class CodeVisualizerStub implements Runnable {
    static final String APP_DISPLAY_NAME = "Codename One Code Visualizer";
    private static final String APP_STORAGE_NAME = "CodenameOneCodeVisualizer";
    private static JFrame frame;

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
        JavaSEPort.setFontFaces(File.separatorChar == '\\' ? "ArialUnicodeMS" : "Arial", "SansSerif", "Monospaced");
        frame = new JFrame(APP_DISPLAY_NAME);
        JavaSEPort.setDefaultPixelMilliRatio(Toolkit.getDefaultToolkit().getScreenResolution() / 25.4
                * JavaSEPort.getRetinaScale());
        Display.init(frame.getContentPane());
        Display.getInstance().setProperty("AppName", APP_DISPLAY_NAME);
        String port = System.getProperty("codevisualizer.mcp.port");
        if (port != null) {
            Display.getInstance().setProperty("codevisualizer.mcp.port", port);
        }
        SwingUtilities.invokeLater(new CodeVisualizerStub());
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
