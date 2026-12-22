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

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The extension's pages are made from the web build's own `index.html`, after the PWA step has
/// versioned every script it loads. The tag matching once assumed unversioned URLs, and every
/// extension with Java of its own failed to build.
class ExtensionPagesTest {
    @TempDir Path temp;

    @Test
    void pagesKeepTheVersionedHostScriptAndDropTheWebAppsOfflineSupport() throws Exception {
        Path bundle = temp.resolve("bundle");
        Files.createDirectories(bundle.resolve("js"));
        Files.copy(Paths.get("../../vm/ByteCodeTranslator/src/javascript/index.html"), bundle.resolve("index.html"));
        Files.copy(Paths.get("../../Ports/JavaScriptPort/src/main/webapp/sw.js"), bundle.resolve("sw.js"));
        put(bundle.resolve("js/cn1-extension-host.js"), "self.host = 1;");
        put(bundle.resolve("worker.js"), "importScripts('translated_app.js');");
        put(bundle.resolve("translated_app.js"), "self.app = 1;");
        JavaScriptPwa.write(bundle.toFile(), request());
        assertTrue(read(bundle.resolve("index.html")).contains("js/cn1-extension-host.js?v="),
                "the web build versions the host script");

        ExtensionUsage usage = new ExtensionUsage();
        usage.pages.add("popup");
        usage.pages.add("options");
        File app = temp.resolve("app").toFile();
        ExtensionPages.write(bundle.toFile(), app, usage);

        Pattern popupScripts = Pattern.compile("<script src=\"ctx-popup\\.js\"></script>\n"
                + "<script src=\"\\.\\./ext-api\\.js\"></script>\n"
                + "<script src=\"js/cn1-extension-host\\.js\\?v=[^\"]+\"></script>");
        String popup = read(new File(app, "popup.html").toPath());
        assertTrue(popupScripts.matcher(popup).find(), popup);
        assertTrue(popup.contains("popup.css"), popup);
        String options = read(new File(app, "options.html").toPath());
        assertTrue(options.contains("<script src=\"ctx-options.js\"></script>"), options);
        assertFalse(options.contains("popup.css"), options);
        for (String page : new String[] {popup, options}) {
            assertFalse(page.contains("cn1-pwa.js"), page);
            assertFalse(page.contains("manifest.json"), page);
        }
        assertFalse(new File(app, "cn1-pwa.js").exists());
        assertFalse(new File(app, "manifest.json").exists());
        assertFalse(new File(app, "sw.js").exists());
        assertFalse(new File(app, "index.html").exists());
    }

    private static BuildRequest request() throws Exception {
        BuildRequest request = new BuildRequest();
        request.setDisplayName("Notes");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB), "png", bytes);
        request.setIcon(bytes.toByteArray());
        return request;
    }

    private static void put(Path file, String text) throws Exception {
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(Path file) throws Exception {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }
}
