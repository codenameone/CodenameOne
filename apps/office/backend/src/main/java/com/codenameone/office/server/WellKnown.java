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

import com.codename1.appkit.server.security.AccountSecurity;
import com.codename1.backend.HttpServer;
import com.codename1.backend.Json;
import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.RestController;
import com.codename1.backend.annotations.Value;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/// `/.well-known/cn1-office`: how the app finds a server from a host name.
///
/// Answers `{"name":..., "api":..., "ws":...}` without a sign-in. `api` is the
/// address the REST calls are made under (the contracts' paths start with
/// `/api`, so it is the server's root) and `ws` the live channel. With
/// `cn1.security.authorizationserver.issuer` set both are absolute; without it
/// they are paths, which the app resolves against the host it asked.
@RestController
public class WellKnown {
    /// Where the description is served.
    public static final String PATH = "/.well-known/cn1-office";

    private final String name;
    private final String issuer;

    public WellKnown(@Value("${office.name:Codename One Office}") String name,
            @Value("${" + AccountSecurity.ISSUER_KEY + ":}") String issuer) {
        this.name = name;
        this.issuer = issuer;
    }

    @GetMapping(PATH)
    public HttpServer.Response describe() throws IOException {
        String root = issuer;
        while (root.endsWith("/")) {
            root = root.substring(0, root.length() - 1);
        }
        String ws = root;
        if (ws.startsWith("https://")) {
            ws = "wss://" + ws.substring(8);
        } else if (ws.startsWith("http://")) {
            ws = "ws://" + ws.substring(7);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("name", name);
        out.put("api", root.length() == 0 ? "/" : root);
        out.put("ws", ws + "/ws/doc");
        return new HttpServer.Response(200, "application/json; charset=utf-8",
                Json.write(out).getBytes("UTF-8"));
    }
}
