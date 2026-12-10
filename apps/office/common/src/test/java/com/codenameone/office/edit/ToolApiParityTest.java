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
package com.codenameone.office.edit;

import com.codename1.ai.Tool;
import com.codename1.testing.junit.CodenameOneTest;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// The assistant / MCP tool list in [EditorTools] is the one registry of what Office
/// can be asked to do. Every tool that makes sense without an open editor must
/// also be reachable over REST and GraphQL, so an integration can do what the
/// assistant does; the rest are named here with the reason they are client only.
///
/// The backend cannot see the client's classes, so the check lives here and reads
/// the shared REST contract and the GraphQL schema from the tree.
@CodenameOneTest
public class ToolApiParityTest {
    /// tool -> {REST route as the shared contract declares it, GraphQL root field}
    private static final Map<String, String[]> SERVER = new HashMap<String, String[]>();
    /// tool -> why it has no server form
    private static final Map<String, String> CLIENT_ONLY = new HashMap<String, String>();

    static {
        SERVER.put("office_open_file", new String[] {"@GET(\"/api/documents\")", "document("});
        SERVER.put("document_read", new String[] {"@GET(\"/api/documents/{id}/content\")", "content"});
        SERVER.put("document_append", new String[] {"@PUT(\"/api/documents/{id}/content\")",
            "updateText("});

        CLIENT_ONLY.put("office_open_path", "opens a path on the user's device");
        CLIENT_ONLY.put("searchDocuments", "searches the private on-device index; end-to-end "
                + "content is never indexed on the server");
        CLIENT_ONLY.put("office_list_commands", "lists the open editor's UI commands");
        CLIENT_ONLY.put("office_run_command", "runs an open editor's UI command");
        CLIENT_ONLY.put("sheet_read", "reads cells through the editor's live model, recalculated");
        CLIENT_ONLY.put("sheet_write", "writes a cell through the editor's model, undoably");
        CLIENT_ONLY.put("createSheetApp", "builds an app view over the open sheet's model");
        CLIENT_ONLY.put("deck_add_slide", "edits the open presentation's model");
        CLIENT_ONLY.put("deck_present", "opens a show on the screen of the app it runs in");
        CLIENT_ONLY.put("deck_show_state", "reads the show on the screen of the app it runs in");
        String macros = "reads the macro parts of a file opened on the device; macros are never "
                + "run or parsed on the server";
        CLIENT_ONLY.put("listLegacyMacros", macros);
        CLIENT_ONLY.put("readLegacyMacro", macros);
        CLIENT_ONLY.put("analyzeMacroRisk", macros);
        CLIENT_ONLY.put("convertMacro", "translates a macro into an on-device script");
    }

    private static String read(String path) throws Exception {
        File f = new File(path);
        if (!f.isFile()) {
            f = new File("apps/office/" + path.substring(3));
        }
        assertTrue(f.isFile(), "missing " + f.getAbsolutePath());
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void everyServerToolHasARestRouteAndAGraphQLField() throws Exception {
        EditorTools.Current c = new EditorTools.Current();
        Set<String> names = new HashSet<String>();
        for (Tool t : EditorTools.create(c, path -> null)) {
            names.add(t.getName());
        }
        for (String n : names) {
            if (!SERVER.containsKey(n) && !CLIENT_ONLY.containsKey(n)) {
                fail("tool " + n + " is neither mapped to a REST route and GraphQL field nor listed "
                        + "as client only with a reason");
            }
        }
        for (String n : SERVER.keySet()) {
            assertTrue(names.contains(n), "mapped tool " + n + " is not in the registry");
        }
        for (String n : CLIENT_ONLY.keySet()) {
            assertTrue(names.contains(n), "excluded tool " + n + " is not in the registry");
        }
        String rest = read("../shared/src/main/java/com/codenameone/office/api/DocumentApi.java");
        String schema = read("../backend/src/main/resources/graphql/office.graphqls");
        for (Map.Entry<String, String[]> e : SERVER.entrySet()) {
            assertTrue(rest.contains(e.getValue()[0]), e.getKey() + ": no REST route " + e.getValue()[0]);
            assertTrue(schema.contains("  " + e.getValue()[1]),
                    e.getKey() + ": no GraphQL field " + e.getValue()[1]);
        }
    }
}
