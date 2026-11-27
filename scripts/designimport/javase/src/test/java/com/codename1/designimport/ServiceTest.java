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
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JPanel;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Drives an import the way an LLM does over MCP: open, look, override, look again, emit.
class ServiceTest {
    @BeforeAll
    static void init() {
        if (!com.codename1.ui.Display.isInitialized()) {
            com.codename1.ui.Display.init(new JPanel());
        }
    }

    private static Map<String, Object> args(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private static Map<String, Object> ok(DesignImportService s, String op, Map<String, Object> a) {
        Map<String, Object> r = new DesignImportMcpTools(s).invokeOnEdt(op, a);
        assertEquals(Boolean.TRUE, r.get("success"), op + " failed: " + r.get("error"));
        return r;
    }

    @Test
    void anImportDrivenThroughTheOperations() throws Exception {
        DesignImportService s = new DesignImportService();
        assertEquals(Boolean.FALSE, s.call("tree", null).get("success"), "nothing is open yet");
        File design = new File("../../../docs/developer-guide/sketch/new-gui-builder-left-toolbar.sketch").getAbsoluteFile();
        Map<String, Object> opened = ok(s, "open", args("path", design.getPath(), "options",
                args("className", "LeftToolbarForm")));
        assertFalse(((List<?>) opened.get("frames")).isEmpty(), "the artboard is a candidate frame");
        ok(s, "run", args());
        Map<String, Object> tree = (Map<String, Object>) ok(s, "tree", args("depth", Integer.valueOf(1))).get("tree");
        List<?> kids = (List<?>) tree.get("children");
        assertNotNull(kids);
        Map<?, ?> first = (Map<?, ?>) kids.get(0);
        String id = (String) first.get("id");

        // Override that node, and the override survives the re-run and is in the options.
        ok(s, "set", args("node", id, "role", "card", "uiid", "PaletteCard"));
        Map<?, ?> again = (Map<?, ?>) ok(s, "tree", args("node", id, "depth", Integer.valueOf(0))).get("tree");
        assertEquals("card", again.get("role"));
        Map<?, ?> opts = (Map<?, ?>) ok(s, "options", args()).get("options");
        assertTrue(((Map<?, ?>) opts.get("overrides")).containsKey(id));
        assertEquals(Boolean.FALSE, s.call("set", args("node", id, "role", "banana")).get("success"));

        List<?> issues = (List<?>) ok(s, "issues", args()).get("issues");
        if (!issues.isEmpty()) {
            String issue = (String) ((Map<?, ?>) issues.get(0)).get("id");
            int before = s.getSession().openIssueCount();
            ok(s, "resolve", args("issue", issue));
            assertTrue(s.getSession().openIssueCount() <= before);
        }

        Map<?, ?> fid = (Map<?, ?>) ok(s, "score", args()).get("fidelity");
        assertTrue(((Number) fid.get("layoutOverlap")).doubleValue() > 0.5, String.valueOf(fid));
        assertNotNull(ok(s, "preview", args("widthDp", Double.valueOf(360))).get("png"));

        File dir = Files.createTempDirectory("designimport-emit").toFile();
        List<?> written = (List<?>) ok(s, "emit", args("dir", dir.getPath())).get("written");
        assertTrue(written.contains("src/main/css/theme.css"), String.valueOf(written));
        String theme = new String(Files.readAllBytes(new File(dir, "src/main/css/theme.css").toPath()), "UTF-8");
        assertTrue(theme.startsWith("@import \"LeftToolbarForm.css\";"), theme);
        assertTrue(containsSuffix(written, "LeftToolbarForm.java"));
        // A second emit must leave the user's own subclass alone.
        File user = find(dir, "LeftToolbarForm.java");
        assertNotNull(user);
        Files.write(user.toPath(), "// mine".getBytes("UTF-8"));
        ok(s, "emit", args("dir", dir.getPath()));
        assertEquals(theme, new String(Files.readAllBytes(new File(dir, "src/main/css/theme.css").toPath()), "UTF-8"),
                "the import is added once");
        assertEquals("// mine", new String(Files.readAllBytes(user.toPath()), "UTF-8"));
        ok(s, "preview", args("path", new File(dir, "p.png").getPath(), "designPath", new File(dir, "d.png").getPath()));
        assertTrue(new File(dir, "p.png").length() > 0 && new File(dir, "d.png").length() > 0);
    }

    @Test
    void everyOperationHasASchemaThatParses() throws Exception {
        for (String op : DesignImportService.OPERATIONS) {
            Map<String, Object> m = DesignImportMcpTools.parse(DesignImportMcpTools.schema(op));
            assertEquals("object", m.get("type"), op);
            assertNotNull(DesignImportMcpTools.describe(op));
        }
    }

    private static boolean containsSuffix(List<?> l, String suffix) {
        for (Object o : l) {
            if (String.valueOf(o).endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }

    private static File find(File dir, String name) {
        File[] fs = dir.listFiles();
        if (fs == null) {
            return null;
        }
        for (File f : fs) {
            if (f.isDirectory()) {
                File r = find(f, name);
                if (r != null) {
                    return r;
                }
            } else if (f.getName().equals(name)) {
                return f;
            }
        }
        return null;
    }
}
