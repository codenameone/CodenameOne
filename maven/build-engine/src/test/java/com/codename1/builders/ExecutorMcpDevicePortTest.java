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
package com.codename1.builders;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ExecutorMcpDevicePortTest {
    @Test
    public void noHintAddsNothing() {
        assertEquals("", Executor.mcpDevicePortInvocation(new BuildRequest()));
    }

    @Test
    public void hintStartsTheServerOnceAndOnlyWhereTheBuildMayServeIt() {
        BuildRequest request = new BuildRequest();
        request.putArgument("mcp.devicePort", "8765");
        String code = Executor.mcpDevicePortInvocation(request);
        assertTrue(code, code.contains("com.codename1.mcp.MCP.startSocketServer(8765);"));
        assertTrue(code, code.contains("!com.codename1.mcp.MCP.isRunning()"));
        assertTrue(code, code.contains("com.codename1.mcp.MCP.isSocketServerAllowedOnThisBuild()"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void aPortOutOfRangeFailsTheBuild() {
        BuildRequest request = new BuildRequest();
        request.putArgument("mcp.devicePort", "70000");
        Executor.mcpDevicePortInvocation(request);
    }

    @Test(expected = IllegalArgumentException.class)
    public void aValueThatIsNotANumberFailsTheBuild() {
        BuildRequest request = new BuildRequest();
        request.putArgument("mcp.devicePort", "auto");
        Executor.mcpDevicePortInvocation(request);
    }
}
