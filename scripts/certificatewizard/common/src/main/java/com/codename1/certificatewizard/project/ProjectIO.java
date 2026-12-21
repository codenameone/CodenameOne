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
 */
package com.codename1.certificatewizard.project;

import com.codename1.io.FileSystemStorage;
import com.codename1.io.JSONParser;
import com.codename1.io.Util;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.Map;

public final class ProjectIO {
    public static final String INPUT_PROPERTY = "certificatewizard.input";

    private ProjectIO() {
    }

    /// Reads `<projectDir>/src/main/resources/surfaces.json` when present. Returns
    /// `null` when the project does not use External Surfaces (no manifest file);
    /// a non-null result means the manifest exists (the `appGroup` value may still
    /// be null when the manifest does not declare one).
    public static SurfacesManifest readSurfacesManifest(String projectDir) {
        if (projectDir == null || projectDir.trim().isEmpty()) {
            return null;
        }
        String path = projectDir + "/src/main/resources/surfaces.json";
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String url = fsUrl(path);
        if (!fs.exists(url)) {
            return null;
        }
        InputStream in = null;
        try {
            in = fs.openInputStream(url);
            Map<String, Object> json = new JSONParser().parseJSON(new InputStreamReader(in, "UTF-8"));
            Object appGroup = json == null ? null : json.get("appGroup");
            return new SurfacesManifest(appGroup == null ? null : appGroup.toString());
        } catch (IOException ex) {
            return new SurfacesManifest(null);
        } finally {
            Util.cleanup(in);
        }
    }

    /// Whether the project carries a browser extension that its macOS and iOS apps embed as a
    /// Safari web extension, so automatic setup has to provision the extension's App ID too.
    ///
    /// The builder decides this from the compiled classes (a subclass of ExtensionApplication,
    /// or a use of BrowserExtension); the wizard has only the sources, so it looks for the same
    /// two names there. A project whose main class is itself the ExtensionApplication has no
    /// app to carry the extension -- the native builds refuse it -- and `javascript.extension`
    /// set to false turns the extension off, so neither gets an App ID.
    ///
    /// @param projectDir      the common module
    /// @param mainSourceName  the main class's file name, such as `MyApp.java`
    /// @param extensionHint   the `codename1.arg.javascript.extension` setting, or null
    public static boolean hasSafariExtension(String projectDir, String mainSourceName, String extensionHint) {
        if (projectDir == null || projectDir.trim().isEmpty() || "false".equals(extensionHint)) {
            return false;
        }
        boolean[] found = new boolean[2];
        for (String root : new String[] {"/src/main/java", "/src/main/kotlin"}) {
            scanForExtension(fsUrl(projectDir + root), mainSourceName, found, 0);
        }
        return found[0] && !found[1];
    }

    // found[0]: some source names the extension API; found[1]: the main class is the extension.
    private static void scanForExtension(String dirUrl, String mainSourceName, boolean[] found, int depth) {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        if (depth > 32 || !fs.exists(dirUrl) || !fs.isDirectory(dirUrl)) {
            return;
        }
        String[] names;
        try {
            names = fs.listFiles(dirUrl);
        } catch (IOException ex) {
            return;
        }
        if (names == null) {
            return;
        }
        String base = dirUrl.endsWith("/") ? dirUrl : dirUrl + "/";
        for (String n : names) {
            String child = base + n;
            if (fs.isDirectory(child)) {
                scanForExtension(child, mainSourceName, found, depth + 1);
            } else if (n.endsWith(".java") || n.endsWith(".kt")) {
                String text = readText(child);
                boolean extendsIt = extendsExtensionApplication(text);
                if (extendsIt || text.indexOf("BrowserExtension") >= 0) {
                    found[0] = true;
                }
                if (extendsIt && n.equals(mainSourceName)) {
                    found[1] = true;
                }
            }
        }
    }

    // `extends ExtensionApplication`, Kotlin's `: ExtensionApplication()`, and either written
    // fully qualified.
    static boolean extendsExtensionApplication(String text) {
        for (String lead : new String[] {"extends ", ": "}) {
            for (String name : new String[] {"ExtensionApplication", "com.codename1.extension.ExtensionApplication"}) {
                if (text.indexOf(lead + name) >= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String readText(String url) {
        InputStream in = null;
        try {
            in = FileSystemStorage.getInstance().openInputStream(url);
            return Util.readToString(in, "UTF-8");
        } catch (IOException ex) {
            return "";
        } finally {
            Util.cleanup(in);
        }
    }

    public static final class SurfacesManifest {
        private final String appGroup;

        SurfacesManifest(String appGroup) {
            this.appGroup = appGroup == null || appGroup.trim().isEmpty() ? null : appGroup.trim();
        }

        public String appGroup() {
            return appGroup;
        }
    }

    public static ProjectBinding loadBinding() {
        String path = System.getProperty(INPUT_PROPERTY);
        if (path == null || path.trim().isEmpty()) {
            return null;
        }
        FileSystemStorage fs = FileSystemStorage.getInstance();
        InputStream in = null;
        try {
            String url = fsUrl(path);
            if (!fs.exists(url)) {
                return null;
            }
            in = fs.openInputStream(url);
            ProjectBinding b = ProjectBinding.parse(Util.readToString(in, "UTF-8"));
            return b.isValid() ? b : null;
        } catch (IOException ex) {
            return null;
        } finally {
            Util.cleanup(in);
        }
    }

    /// A `file://` URL for an OS path, as `FileSystemStorage` expects.
    ///
    /// The same in all four desktop tools (Settings, GUI Builder, Game Builder,
    /// Certificate Wizard), because they read the same launch binding. A Windows
    /// drive-letter path (`C:\Users\...`) needs a slash before the drive:
    /// without it, stripping the `file://` prefix on the consumer side yields a
    /// drive-relative `/C:\...` that resolves to `C:\C:\...` and silently
    /// breaks every project-file read. Backslashes become forward slashes, and a
    /// value that is already a URL passes through.
    public static String fsUrl(String path) {
        if (path == null) {
            return null;
        }
        if (path.startsWith("file:") || path.indexOf("://") > 0) {
            return path;
        }
        String normalized = path.replace('\\', '/');
        if (normalized.length() > 1 && normalized.charAt(1) == ':') {
            return "file:///" + normalized;
        }
        return "file://" + normalized;
    }
}
