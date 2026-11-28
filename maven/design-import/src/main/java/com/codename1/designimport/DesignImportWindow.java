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

import com.codename1.impl.javase.JavaSEPort;
import com.codename1.ui.Display;

import java.awt.FileDialog;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

/// The desktop window the app runs in, on the JavaSE port.
public final class DesignImportWindow implements Runnable {
    static final String APP_DISPLAY_NAME = "Codename One Design Import";

    /// The exit status when the window was closed before anything was written.
    public static final int CLOSED_WITHOUT_IMPORT = 4;

    private static JFrame frame;

    private DesignImportWindow() {
    }

    /// The import wizard with no project yet, as `scripts/designimport` starts it: the design
    /// and the folder to write into are chosen in its steps. `-Ddesignimport.workbench=true`
    /// opens the bare workbench instead.
    public static void main(String[] args) {
        if (Boolean.getBoolean("designimport.workbench")) {
            open(null);
            return;
        }
        ImportWizard.Config c = new ImportWizard.Config();
        String file = System.getProperty("designimport.open");
        if (file != null && file.length() > 0) {
            c.design = file;
        }
        open(c);
    }

    /// Opens the import wizard for a project. The process exits when the wizard finishes
    /// (status 0) or the window closes first ([#CLOSED_WITHOUT_IMPORT]).
    public static void wizard(ImportWizard.Config config) {
        open(config);
    }

    private static void open(ImportWizard.Config config) {
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println("[design-import] there is no display to open the window on; name the design"
                    + " (-Dcn1.design=...) to import it without one");
            System.exit(2);
            return;
        }
        System.setProperty("apple.awt.application.name", APP_DISPLAY_NAME);
        System.setProperty("sun.awt.application.name", APP_DISPLAY_NAME);
        if (DesignImportWindow.class.getResource("/NativeTheme.res") != null) {
            JavaSEPort.setNativeTheme("/NativeTheme.res");
        }
        JavaSEPort.blockMonitors();
        JavaSEPort.setAppHomeDir(".CodenameOneDesignImport");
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
        if (config != null) {
            config.onFinish = new Runnable() {
                @Override
                public void run() {
                    System.exit(0);
                }
            };
            DesignImportApp.wizard = config;
        }
        DesignImportApp.chooser = new ImportWizard.Chooser() {
            @Override
            public String choose(String current) {
                return pick(current);
            }

            @Override
            public String chooseFolder(String current) {
                return pickFolder(current);
            }
        };
        SwingUtilities.invokeLater(new DesignImportWindow());
    }

    /// A folder chooser on the Swing thread while the EDT waits.
    static String pickFolder(final String current) {
        final AtomicReference<String> chosen = new AtomicReference<String>();
        Display.getInstance().invokeAndBlock(new Runnable() {
            @Override
            public void run() {
                try {
                    SwingUtilities.invokeAndWait(new Runnable() {
                        @Override
                        public void run() {
                            javax.swing.JFileChooser c = new javax.swing.JFileChooser(current);
                            c.setDialogTitle("Choose the application's folder");
                            c.setFileSelectionMode(javax.swing.JFileChooser.DIRECTORIES_ONLY);
                            if (c.showOpenDialog(frame) == javax.swing.JFileChooser.APPROVE_OPTION) {
                                chosen.set(c.getSelectedFile().getAbsolutePath());
                            }
                        }
                    });
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (java.lang.reflect.InvocationTargetException ex) {
                    throw new IllegalStateException(ex);
                }
            }
        });
        return chosen.get();
    }

    /// The platform's own file dialog, shown on the Swing thread while the EDT waits.
    static String pick(final String current) {
        final AtomicReference<String> chosen = new AtomicReference<String>();
        Display.getInstance().invokeAndBlock(new Runnable() {
            @Override
            public void run() {
                try {
                    SwingUtilities.invokeAndWait(new Runnable() {
                        @Override
                        public void run() {
                            FileDialog d = new FileDialog(frame, "Choose a design", FileDialog.LOAD);
                            if (current != null && current.length() > 0) {
                                File f = new File(current);
                                d.setDirectory(f.isDirectory() ? f.getPath() : f.getParent());
                            }
                            d.setFilenameFilter((dir, name) -> ImportWizard.isDesign(name));
                            d.setVisible(true);
                            if (d.getFile() != null) {
                                chosen.set(new File(d.getDirectory(), d.getFile()).getAbsolutePath());
                            }
                        }
                    });
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (InvocationTargetException ex) {
                    com.codename1.io.Log.e(ex);
                }
            }
        });
        return chosen.get();
    }

    private static final class Closing extends java.awt.event.WindowAdapter {
        @Override
        public void windowClosing(java.awt.event.WindowEvent e) {
            System.exit(DesignImportApp.wizard == null ? 0 : CLOSED_WITHOUT_IMPORT);
        }
    }

    private static void startApp() {
        DesignImportApp app = new DesignImportApp();
        app.init(null);
        app.start();
    }

    @Override
    public void run() {
        // Closing the window before the wizard wrote anything is not a failure, but it is
        // not an import either: the build tool says so instead of reporting success.
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new Closing());
        frame.getContentPane().setPreferredSize(new java.awt.Dimension(1480, 920));
        frame.pack();
        frame.setLocationByPlatform(true);
        frame.setVisible(true);
        Display.getInstance().callSerially(DesignImportWindow::startApp);
    }
}
