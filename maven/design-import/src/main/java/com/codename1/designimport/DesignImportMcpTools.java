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

import com.codename1.ai.Tool;
import com.codename1.ai.ToolHandler;
import com.codename1.io.JSONParser;
import com.codename1.mcp.MCP;
import com.codename1.ui.Display;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.util.LinkedHashMap;
import java.util.Map;

/// The tool's operations as MCP tools, `designimport_<operation>`, so an LLM can run an
/// import end to end without a window: open, inspect the tree and the issues, override what
/// it disagrees with, render the preview, read the score, and emit.
public final class DesignImportMcpTools {
    private final DesignImportService service;
    private Runnable onChange;

    public DesignImportMcpTools(DesignImportService service) {
        this.service = service;
    }

    /// Called on the EDT after an operation that may have changed the session.
    public void setOnChange(Runnable r) {
        onChange = r;
    }

    /// The JSON schema of one operation's arguments.
    static String schema(String op) {
        String obj = "{\"type\":\"object\",\"properties\":{";
        String variant = "\"variant\":{\"type\":\"string\",\"enum\":[\"phone\",\"tablet\",\"desktop\"]}";
        if ("open".equals(op)) {
            return obj + "\"path\":{\"type\":\"string\",\"description\":\"Absolute path of a .psd, .sketch, .fig, .svg or .cn1art file, or of a React/HTML prototype (.html, a folder with index.html, or a .jsx beside one; needs Chrome)\"},"
                    + "\"base64\":{\"type\":\"string\"},\"name\":{\"type\":\"string\"},\"options\":{\"type\":\"object\"}}}";
        }
        if ("options".equals(op)) {
            return obj + "\"set\":{\"type\":\"object\",\"description\":\"Keys of the options map to change, e.g. "
                    + "variants:[{scope,kind}], className, maxContentWidthDp, scrollable, tabletBreakpointDp\"}}}";
        }
        if ("run".equals(op)) {
            return obj + "\"stage\":{\"type\":\"string\",\"description\":\"Stop after this stage: "
                    + "scope, detect, structure, classify, layout, responsive, style or emit\"}}}";
        }
        if ("tree".equals(op)) {
            return obj + "\"node\":{\"type\":\"string\"},\"depth\":{\"type\":\"integer\"}," + variant + "}}";
        }
        if ("issues".equals(op)) {
            return obj + "\"openOnly\":{\"type\":\"boolean\"},\"stage\":{\"type\":\"string\"}}}";
        }
        if ("set".equals(op)) {
            return obj + "\"node\":{\"type\":\"string\"},\"role\":{\"type\":\"string\"},\"layout\":{\"type\":\"string\"},"
                    + "\"align\":{\"type\":\"string\"},\"uiid\":{\"type\":\"string\"},\"field\":{\"type\":\"string\"},"
                    + "\"excluded\":{\"type\":\"boolean\"},\"rasterize\":{\"type\":\"boolean\"},\"flag\":{\"description\":\"a person marked it as converted wrong: their note; false clears it\"},"
                    + "\"columns\":{\"type\":\"integer\"},\"gap\":{\"type\":\"number\"}},\"required\":[\"node\"]}";
        }
        if ("resolve".equals(op)) {
            return obj + "\"issue\":{\"type\":\"string\"}},\"required\":[\"issue\"]}";
        }
        if ("preview".equals(op)) {
            return obj + "\"widthDp\":{\"type\":\"number\"},\"heightPx\":{\"type\":\"integer\"},"
                    + "\"path\":{\"type\":\"string\",\"description\":\"Write the PNG here instead of returning it\"},"
                    + "\"designPath\":{\"type\":\"string\",\"description\":\"Also write the design's render here\"},"
                    + variant + "}}";
        }
        if ("score".equals(op)) {
            return obj + "\"widthDp\":{\"type\":\"number\"}," + variant + "}}";
        }
        if ("emit".equals(op)) {
            return obj + "\"dir\":{\"type\":\"string\",\"description\":\"A project's common module; omit to get "
                    + "the files inline\"}}}";
        }
        return obj + "}}";
    }

    static String describe(String op) {
        if ("open".equals(op)) {
            return "Opens a design file and lists the frames that look like screens.";
        } else if ("frames".equals(op)) {
            return "Lists candidate frames: id, name, bounds, guessed form factor.";
        } else if ("options".equals(op)) {
            return "Reads or changes the import options: scope variants, class name, responsive levers.";
        } else if ("run".equals(op)) {
            return "Runs the pipeline (optionally up to one stage) and returns the stage log and issue counts.";
        } else if ("tree".equals(op)) {
            return "Returns the imported tree: each node's role, confidence, reason, layout and bounds.";
        } else if ("issues".equals(op)) {
            return "Returns warnings, TODOs and the CSS compromises made, with a fix hint for each.";
        } else if ("set".equals(op)) {
            return "Overrides the importer's decision for one node (role, layout, uiid, field name, exclusion) "
                    + "and re-runs.";
        } else if ("resolve".equals(op)) {
            return "Marks an issue accepted.";
        } else if ("preview".equals(op)) {
            return "Renders the generated form at a width, as a PNG (base64 or written to a path).";
        } else if ("score".equals(op)) {
            return "Compares the generated form with the design: pixel similarity and component-box overlap.";
        }
        return "Writes the Form, its Base class, theme.css, images and a unit test.";
    }

    /// Registers every operation with the MCP server.
    public void register() {
        MCP.getServer().setServerInfo("codename-one-design-import", "8.0-SNAPSHOT");
        for (int i = 0; i < DesignImportService.OPERATIONS.size(); i++) {
            final String op = DesignImportService.OPERATIONS.get(i);
            MCP.addTool(new Tool("designimport_" + op, describe(op), schema(op), new ToolHandler() {
                @Override
                public String invoke(String argumentsJson) throws Exception {
                    return JSONParser.toJson(invokeOnEdt(op, parse(argumentsJson)));
                }
            }));
        }
    }

    /// Runs one operation on the EDT, which the preview's components need.
    public Map<String, Object> invokeOnEdt(final String op, final Map<String, Object> args) {
        final Object[] out = new Object[1];
        Runnable r = new Runnable() {
            @Override
            public void run() {
                out[0] = service.call(op, args);
                if (onChange != null && !"tree".equals(op) && !"issues".equals(op) && !"frames".equals(op)) {
                    onChange.run();
                }
            }
        };
        if (Display.getInstance().isEdt()) {
            r.run();
        } else {
            Display.getInstance().callSeriallyAndWait(r);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) out[0]; // NOPMD - call() always answers a map
        return m;
    }

    static Map<String, Object> parse(String json) throws java.io.IOException {
        if (json == null || json.trim().length() == 0) {
            return new LinkedHashMap<String, Object>();
        }
        JSONParser p = new JSONParser();
        return p.parseJSON(new InputStreamReader(new ByteArrayInputStream(json.getBytes("UTF-8")), "UTF-8"));
    }
}
