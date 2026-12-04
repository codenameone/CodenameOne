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
package com.codenameone.office.server.workflow;

import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.RestController;
import com.codename1.backend.annotations.Value;
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.security.crypto.KeyFiles;

import java.io.IOException;

/// Publishes the LTI tool's public keys at [#PATH], the "public keyset URL" an LMS
/// administrator enters when registering Office. The private key is the PEM file named by
/// `office.lti.tool-key`; with none configured the set is empty and LTI is off.
@RestController
public class LtiJwksEndpoint {
    /// Where the keys are published.
    public static final String PATH = "/lti/jwks";

    private final String keyPath;

    /// The endpoint for the configured key.
    public LtiJwksEndpoint(@Value("${office.lti.tool-key:}") String keyPath) {
        this.keyPath = keyPath;
    }

    /// The tool for the configured key, or null when none is configured.
    ///
    /// #### Parameters
    ///
    /// - `clientId`: the client id the platform issued to Office
    public LtiTool tool(String clientId) throws IOException {
        if (keyPath == null || keyPath.isEmpty()) {
            return null;
        }
        return new LtiTool(Jwk.ofPrivateKey(KeyFiles.readPrivateKey(keyPath)), clientId);
    }

    /// The JWK Set.
    @GetMapping(PATH)
    public HttpServer.Response jwks() throws IOException {
        LtiTool t = tool("");
        String json = t == null ? "{\"keys\":[]}" : t.jwks();
        return new HttpServer.Response(200, "application/json", json.getBytes("UTF-8"));
    }
}
