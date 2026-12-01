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

import com.codename1.art.ArtDocument;
import com.codename1.art.ArtNode;
import com.codename1.art.GroupNode;
import com.codename1.art.TextNode;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JPanel;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/// React/HTML prototypes: the dump-to-document conversion always, the Chrome run when a
/// browser is installed.
class HtmlPrototypeTest {
    @BeforeAll
    static void init() {
        if (!com.codename1.ui.Display.isInitialized()) {
            com.codename1.ui.Display.init(new JPanel());
        }
    }

    private static final String STYLE = "\"bg\":0,\"bt\":0,\"br\":0,\"bb\":0,\"bl\":0,\"bc\":0,\"rad\":[0,0,0,0],\"op\":1,"
            + "\"pt\":0,\"pr\":0,\"pb\":0,\"pl\":0,\"rg\":0,\"cg\":0,\"pos\":\"static\",\"ta\":\"start\",\"lh\":\"normal\"";

    private static final String FONT = "\"ff\":\"Inter, sans-serif\",\"fs\":16,\"c\":4278190080";

    /// A fixed header, a flex row with a gap, and a button inside it.
    static final String DUMP = "{\"w\":390,\"h\":1200,\"bg\":4294967295,\"failed\":[],\"errors\":[],\"scripts\":[],"
            + "\"textLength\":20,\"root\":{\"t\":\"body\",\"x\":0,\"y\":0,\"w\":390,\"h\":1200,\"s\":{" + STYLE + ",\"display\":\"block\"},"
            + "\"ch\":["
            + "{\"t\":\"header\",\"x\":0,\"y\":0,\"w\":390,\"h\":56,\"s\":{" + STYLE.replace("\"pos\":\"static\"", "\"pos\":\"fixed\"")
                    .replace("\"bg\":0", "\"bg\":4280295456") + ",\"display\":\"block\"},"
            + "\"runs\":[{\"text\":\"Inbox\"," + FONT + ",\"fw\":700}],\"tb\":{\"x\":16,\"y\":16,\"w\":50,\"h\":24,\"lines\":1}},"
            + "{\"t\":\"div\",\"x\":0,\"y\":80,\"w\":390,\"h\":48,\"s\":{" + STYLE.replace("\"cg\":0", "\"cg\":12")
            + ",\"display\":\"flex\",\"fd\":\"row\",\"fw\":\"nowrap\",\"ai\":\"center\"},\"ch\":["
            + "{\"t\":\"span\",\"x\":16,\"y\":92,\"w\":100,\"h\":24,\"s\":{" + STYLE + ",\"display\":\"inline\"},"
            + "\"runs\":[{\"text\":\"Hello\"," + FONT + ",\"fw\":400}],\"tb\":{\"x\":16,\"y\":92,\"w\":40,\"h\":24,\"lines\":1}},"
            + "{\"t\":\"button\",\"x\":200,\"y\":84,\"w\":120,\"h\":40,\"s\":{"
            + STYLE.replace("\"rad\":[0,0,0,0]", "\"rad\":[8,8,8,8]").replace("\"bg\":0", "\"bg\":4282549247")
            + ",\"display\":\"inline-block\"},"
            + "\"runs\":[{\"text\":\"Send\"," + FONT + ",\"fw\":400}],\"tb\":{\"x\":240,\"y\":92,\"w\":40,\"h\":24,\"lines\":1}}"
            + "]}]}}";

    @Test
    void aDumpBecomesNamedGroupsWithLayoutHints() throws Exception {
        Map<String, Object> d = HtmlPrototypeReader.parseJson(DUMP);
        List<Map<String, Object>> dumps = new ArrayList<Map<String, Object>>();
        dumps.add(d);
        ArtDocument doc = HtmlPrototypeReader.build(dumps, null);
        GroupNode button = find(doc.getRoot(), "Button");
        assertNotNull(button, "the button is a named group");
        assertEquals("Button Send", button.getName());
        assertTrue(texts(button).contains("Send"), "the button keeps its text");
        assertEquals("8", button.getChildren().get(0).getAttribute("cornerRadius"));
        ArtNode row = findAttr(doc.getRoot(), "layoutMode");
        assertNotNull(row);
        assertEquals("HORIZONTAL", row.getAttribute("layoutMode"));
        assertEquals("12", row.getAttribute("itemSpacing"));
        assertEquals("CENTER", row.getAttribute("counterAxisAlignItems"));
        GroupNode header = find(doc.getRoot(), "Header");
        assertNotNull(header);
        assertEquals("true", header.getAttribute("fixed"));
        List<ScopeStage.Frame> frames = ScopeStage.candidates(doc);
        assertEquals("Phone", frames.get(0).name);
    }

    @Test
    void anEmptyRenderNamesTheUnreachableScript() throws Exception {
        final Map<String, Object> d = HtmlPrototypeReader.parseJson("{\"w\":390,\"h\":844,\"textLength\":0,"
                + "\"failed\":[\"https://unpkg.com/react/umd/react.development.js\"],\"errors\":[],"
                + "\"scripts\":[\"https://unpkg.com/react/umd/react.development.js\"],"
                + "\"root\":{\"t\":\"body\",\"x\":0,\"y\":0,\"w\":390,\"h\":0,\"s\":{\"display\":\"block\"}}}");
        java.io.IOException ex = assertThrows(java.io.IOException.class, () -> HtmlPrototypeReader.checkRendered(d));
        assertTrue(ex.getMessage().contains("unpkg.com"), ex.getMessage());
    }

    @Test
    void aPrototypeRunsThroughChrome(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(HtmlPrototypeReader.findChrome() != null, "no Chrome installed");
        // Vanilla script builds the DOM after load, as React would, with nothing from a CDN.
        String html = "<!doctype html><html><head><title>Sign in</title><style>"
                + "body{margin:0;font-family:sans-serif;background:#f4f4f8}"
                + "header{position:fixed;top:0;left:0;right:0;height:56px;background:#3050ff;color:#fff;padding:16px}"
                + "main{padding:96px 16px 16px;display:flex;flex-direction:column;gap:16px}"
                + "input{height:44px;border:1px solid #888;border-radius:8px;padding:0 12px;font-size:16px}"
                + "button{height:48px;border:0;border-radius:24px;background:#3050ff;color:#fff;font-size:16px}"
                + "</style></head><body><div id=\"root\"></div><script>"
                + "window.addEventListener('DOMContentLoaded',function(){setTimeout(function(){"
                + "var r=document.getElementById('root');"
                + "r.innerHTML='<header>Welcome back</header><main><p>Sign in to continue.</p>"
                + "<input type=\"email\" placeholder=\"Email address\"><button>Sign in</button></main>';"
                + "},50);});</script></body></html>";
        File f = dir.resolve("index.html").toFile();
        Files.write(f.toPath(), html.getBytes("UTF-8"));
        DesignImportService s = new DesignImportService();
        Map<String, Object> opened = s.call("open", args("path", f.getPath()));
        assertEquals(Boolean.TRUE, opened.get("success"), String.valueOf(opened.get("error")));
        List<?> frames = (List<?>) opened.get("frames");
        System.out.println("html e2e frames: " + frames);
        assertTrue(frames.size() >= 2, String.valueOf(frames));
        Map<String, Object> run = s.call("run", args());
        assertEquals(Boolean.TRUE, run.get("success"), String.valueOf(run.get("error")));
        Map<?, ?> tree = (Map<?, ?>) s.call("tree", args("depth", Integer.valueOf(20))).get("tree");
        StringBuilder roles = new StringBuilder();
        walk(tree, roles);
        String all = roles.toString();
        System.out.println("html e2e tree: " + all);
        assertTrue(all.contains("button:"), all);
        assertTrue(all.contains("text_field:"), all);
        assertTrue(all.contains("Sign in to continue"), all);
    }

    private static void walk(Map<?, ?> n, StringBuilder sb) {
        sb.append(n.get("role")).append(':').append(n.get("name")).append('/').append(n.get("text")).append("; ");
        Object ch = n.get("children");
        if (ch instanceof List) {
            for (Object c : (List<?>) ch) {
                if (c instanceof Map) {
                    walk((Map<?, ?>) c, sb);
                }
            }
        }
    }

    private static Map<String, Object> args(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private static GroupNode find(GroupNode g, String prefix) {
        for (ArtNode c : g.getChildren()) {
            if (c instanceof GroupNode) {
                if (c.getName() != null && c.getName().startsWith(prefix)) {
                    return (GroupNode) c;
                }
                GroupNode r = find((GroupNode) c, prefix);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }

    private static ArtNode findAttr(GroupNode g, String key) {
        for (ArtNode c : g.getChildren()) {
            if (c.getAttribute(key) != null) {
                return c;
            }
            if (c instanceof GroupNode) {
                ArtNode r = findAttr((GroupNode) c, key);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }

    private static String texts(GroupNode g) {
        StringBuilder sb = new StringBuilder();
        for (ArtNode c : g.getChildren()) {
            if (c instanceof TextNode) {
                sb.append(((TextNode) c).getText());
            } else if (c instanceof GroupNode) {
                sb.append(texts((GroupNode) c));
            }
        }
        return sb.toString();
    }
}
