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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JPanel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// A person marks an element as converted wrong: it is an issue on every run, with the note,
/// until the mark is cleared.
class FlagTest {
    @Test
    void aMarkedElementIsAnIssueUntilCleared() throws Exception {
        if (!com.codename1.ui.Display.isInitialized()) {
            com.codename1.ui.Display.init(new JPanel());
        }
        File doc = new File("../../docs/developer-guide/sketch/new-gui-builder-drag-button.sketch").getAbsoluteFile();
        DesignImportMcpTools tools = new DesignImportMcpTools(new DesignImportService());
        assertEquals(Boolean.TRUE, tools.invokeOnEdt("open", map("path", doc.getPath())).get("success"));
        assertEquals(Boolean.TRUE, tools.invokeOnEdt("run", map()).get("success"));
        Map<?, ?> tree = (Map<?, ?>) tools.invokeOnEdt("tree", map()).get("tree");
        String node = String.valueOf(((Map<?, ?>) ((List<?>) tree.get("children")).get(0)).get("id"));

        tools.invokeOnEdt("set", map("node", node, "flag", "the icon is a blob"));
        assertTrue(flagged(tools).contains("the icon is a blob"), flagged(tools));
        tools.invokeOnEdt("run", map());
        assertTrue(flagged(tools).contains("the icon is a blob"), "the mark survives a rerun");

        tools.invokeOnEdt("set", map("node", node, "flag", Boolean.FALSE));
        assertEquals("", flagged(tools));
    }

    private static String flagged(DesignImportMcpTools tools) {
        StringBuilder sb = new StringBuilder();
        for (Object o : (List<?>) tools.invokeOnEdt("issues", map()).get("issues")) {
            Map<?, ?> is = (Map<?, ?>) o;
            if ("flagged".equals(is.get("kind"))) {
                sb.append(is.get("message"));
            }
        }
        return sb.toString();
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }
}
