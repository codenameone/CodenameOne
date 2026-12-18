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
package com.codenameone.office;

import com.codename1.ai.Tool;
import com.codename1.ai.ToolHandler;
import com.codename1.mcp.MCP;
import com.codename1.ui.CN;

/// The app with one more MCP tool, `office_tour_next`, which puts the next screen of
/// [OfficeScreenTour] up. It is the simulator's main class when every screen is held
/// to the simulator's `sim_verify` check (unlabeled controls, cut-off text, contrast,
/// landscape, the largest text size), which only judges the screen that is showing:
///
/// ```
/// CN1_MCP_PORT=8765 CN1_AGENT_BACKGROUND=1 CN1_SIMULATOR_HIDDEN=1 java -cp ... \
///     com.codename1.impl.javase.Simulator com.codenameone.office.OfficeVerifyApp -force
/// java Sim.java call office_tour_next '{}'    # "step:<name>", "step:" or "done"
/// java Sim.java settle && java Sim.java verify out/<name>
/// ```
///
/// It lives with the tests so the shipped app carries no navigation hook.
public class OfficeVerifyApp extends OfficeApp {
    private OfficeScreenTour tour;

    @Override
    public void runApp() {
        MCP.addTool(new Tool("office_tour_next",
                "Shows the next screen of the office screen tour. Answers step:<name> for a screen to "
                        + "check, step: for a step that only closed the last one, done after the last.",
                "{\"type\":\"object\",\"properties\":{}}",
                new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) {
                        final String[] out = new String[1];
                        Runnable r = () -> out[0] = advance();
                        if (CN.isEdt()) {
                            r.run();
                        } else {
                            CN.callSeriallyAndWait(r);
                        }
                        return out[0];
                    }
                }));
        // after the tool: starting the app does not return before its first screen is up
        super.runApp();
    }

    private String advance() {
        if (tour == null) {
            tour = new OfficeScreenTour();
        }
        if (!tour.hasNext()) {
            return "done";
        }
        String name = tour.next();
        return "step:" + (name == null ? "" : name);
    }
}
