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
package com.codenameone.office.server;

import com.codename1.backend.Json;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@BackendTest
class OpenApiTest {
    static final String[] VERBS = {"GET", "POST", "PUT", "DELETE"};

    @Autowired
    private MockMvc mvc;

    /// Every `METHOD path` declared by the shared `@RestClient` contracts, read from
    /// their sources.
    static List<String> declaredRoutes() throws Exception {
        File dir = new File("../shared/src/main/java/com/codenameone/office/api");
        List<String> out = new ArrayList<String>();
        File[] files = dir.listFiles();
        assertNotNull(files);
        for (File f : files) {
            if (!f.getName().endsWith("Api.java")) {
                continue;
            }
            String src = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            for (String verb : VERBS) {
                String marker = "@" + verb + "(\"";
                int at = src.indexOf(marker);
                while (at >= 0) {
                    int start = at + marker.length();
                    out.add(verb + " " + src.substring(start, src.indexOf('"', start)));
                    at = src.indexOf(marker, start);
                }
            }
        }
        return out;
    }

    @Test
    void theSpecIsGeneratedFromTheEndpointsAndIsPublic() throws Exception {
        // The runtime serves the build-written document at SecurityConfig.OPENAPI
        // (cn1.openapi.path) in a real server; MockMvc does not link that handler, so
        // read what the build wrote and check only that the path is public here.
        assertTrue(Http.status(mvc, get(SecurityConfig.OPENAPI)) != 401);
        assertTrue(Http.status(mvc, get(SecurityConfig.API_DOCS)) != 401);
        assertTrue(Http.status(mvc, get("/api/documents")) == 401);
        byte[] raw = Files.readAllBytes(new File("target/classes/META-INF/cn1/openapi.json").toPath());
        Map spec = Json.parseObject(new String(raw, StandardCharsets.UTF_8));
        assertEquals("3.1.0", spec.get("openapi"));
        Map info = (Map) spec.get("info");
        assertNotNull(info.get("title"));
        assertNotNull(info.get("version"));
        Map paths = (Map) spec.get("paths");
        List<String> routes = declaredRoutes();
        assertTrue(routes.size() > 20, routes.toString());
        assertTrue(routes.contains("POST /api/apikeys"));
        for (String route : routes) {
            int sp = route.indexOf(' ');
            Map item = (Map) paths.get(route.substring(sp + 1));
            assertNotNull(item, "missing path " + route);
            String verb = route.substring(0, sp);
            StringBuilder lower = new StringBuilder();
            for (int i = 0; i < verb.length(); i++) {
                lower.append((char) (verb.charAt(i) + 32));
            }
            Map op = (Map) item.get(lower.toString());
            assertNotNull(op, "missing operation " + route);
            assertNotNull(op.get("responses"), route);
            assertNotNull(op.get("operationId"), route);
        }
        Map components = (Map) spec.get("components");
        Map schemes = (Map) components.get("securitySchemes");
        assertEquals("bearer", ((Map) schemes.get("bearerAuth")).get("scheme"));
        assertEquals("X-API-Key", ((Map) schemes.get("apiKey")).get("name"));
        Map schemas = (Map) components.get("schemas");
        String[] dtos = {"ApiKeyDto", "DocumentDto", "NewDocumentDto", "ContentDto",
            "WorkflowDto", "ShareDto"};
        for (String dto : dtos) {
            Map schema = (Map) schemas.get(dto);
            assertNotNull(schema, "missing schema " + dto);
            assertEquals("object", schema.get("type"), dto);
            assertNotNull(schema.get("properties"), dto);
        }
    }
}
