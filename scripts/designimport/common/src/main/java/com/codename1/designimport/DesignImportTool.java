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

import com.codename1.ui.Form;

/// The Design Import desktop app.
public class DesignImportTool {
    private Form current;

    private final DesignImportService service = new DesignImportService();

    public void init(Object context) {
        DesignImportMcpTools tools = new DesignImportMcpTools(service);
        tools.register();
        String port = System.getProperty("designimport.mcp.port");
        if (port != null && port.trim().length() > 0 && !com.codename1.mcp.MCP.isRunning()) {
            try {
                com.codename1.mcp.MCP.startSocketServer(Integer.parseInt(port.trim()));
            } catch (NumberFormatException ex) {
                com.codename1.io.Log.p("designimport.mcp.port is not a number: " + port);
            }
        }
    }

    public void start() {
        if (current != null) {
            current.show();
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
