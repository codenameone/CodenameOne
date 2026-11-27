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

import com.codename1.io.Log;
import com.codename1.ui.Form;
import com.codename1.ui.plaf.UIManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/// The Design Import desktop app: the import wizard when it was started for a project, the
/// bare workbench otherwise. It also serves MCP on a loopback port when
/// `designimport.mcp.port` is set, so an LLM can watch and drive the same session.
public class DesignImportApp {
    private Form current;
    private final DesignImportService service = new DesignImportService();

    /// What the wizard starts from; null for the bare workbench.
    static ImportWizard.Config wizard;

    /// Opens the file picker; the window installs one, a test has none.
    static ImportWizard.Chooser chooser;

    public void init(Object context) {
        installTheme();
        DesignImportMcpTools tools = new DesignImportMcpTools(service);
        tools.register();
        String port = System.getProperty("designimport.mcp.port");
        if (port != null && port.trim().length() > 0 && !com.codename1.mcp.MCP.isRunning()) {
            try {
                com.codename1.mcp.MCP.startSocketServer(Integer.parseInt(port.trim()));
            } catch (NumberFormatException ex) {
                Log.p("designimport.mcp.port is not a number: " + port);
            }
        }
    }

    /// Compiles the tool's own stylesheet and installs it. It ships as CSS inside the jar
    /// rather than as a compiled theme, so there is one file to edit and no build step for it.
    public static void installTheme() {
        InputStream in = DesignImportApp.class.getResourceAsStream("workbench.css");
        if (in == null) {
            Log.p("Design Import: workbench.css is missing from the class path");
            return;
        }
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) {
                bo.write(b, 0, n);
            }
            com.codename1.ui.util.MutableResource res = new com.codename1.ui.util.MutableResource();
            new com.codename1.ui.css.CSSThemeCompiler().compile(new String(bo.toByteArray(), "UTF-8"), res, "Theme");
            UIManager.getInstance().setThemeProps(res.getTheme("Theme"));
        } catch (IOException ex) {
            Log.e(ex);
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
                // nothing was written
            }
        }
    }

    public void start() {
        if (current != null) {
            current.show();
            return;
        }
        if (wizard != null) {
            ImportWizard w = new ImportWizard(service, wizard, chooser);
            current = w.getForm();
            w.start();
            return;
        }
        Workbench w = new Workbench(service);
        current = w.getForm();
        current.show();
        String file = System.getProperty("designimport.open");
        if (file != null && file.length() > 0) {
            w.open(file);
        }
    }

    public void stop() {
    }

    public void destroy() {
    }
}
