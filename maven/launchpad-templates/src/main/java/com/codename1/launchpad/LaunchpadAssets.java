/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
 */package com.codename1.launchpad;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/// The static files the Launchpad pages link to, served at `/l/assets/{name}`.
///
/// The pages name these paths as static attributes (the compiled templates refuse a
/// dynamic script or stylesheet URL), so a server that renders the pages must serve
/// exactly these files there. Only the names below are readable; anything else
/// answers null, so the route can never reach another resource on the class path.
/// A native image needs the resource pattern `com/codename1/launchpad/assets/*`
/// registered.
public final class LaunchpadAssets {
    private static final String[] NAMES = {"launchpad.css", "launchpad.js", "htmx-2.0.11.min.js"};

    private LaunchpadAssets() {}

    /// Returns the bytes of the asset, or null for a name that is not an asset.
    public static byte[] read(String name) throws IOException {
        if (contentType(name) == null) {
            return null;
        }
        try (InputStream in = LaunchpadAssets.class.getResourceAsStream("assets/" + name)) {
            if (in == null) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count = in.read(buffer);
            while (count >= 0) {
                out.write(buffer, 0, count);
                count = in.read(buffer);
            }
            return out.toByteArray();
        }
    }

    /// Returns the content type of the asset, or null for a name that is not an asset.
    public static String contentType(String name) {
        for (String asset : NAMES) {
            if (asset.equals(name)) {
                return name.endsWith(".css") ? "text/css; charset=utf-8" : "text/javascript; charset=utf-8";
            }
        }
        return null;
    }
}
