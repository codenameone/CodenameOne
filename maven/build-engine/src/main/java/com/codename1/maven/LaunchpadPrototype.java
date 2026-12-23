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
package com.codename1.maven;

import com.codename1.build.Log;
import com.codename1.builders.BuildException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/// A playable prototype for a launch page: a small app with an idea's screens, built for the
/// browser. It lives in `launchpad/prototypes/<name>`:
///
/// - `shots/*.png` -- a picture of each screen, for the page's screenshots
/// - `prototype.json` -- the screens and the taps between them, from the Design Import tool
/// - `app.zip` -- the browser build, with the start screen's picture in it as `lp-poster`,
///   which the page shows until a visitor taps it
///
/// The app is the class `<package>.Prototype<Name>`. Design Import writes it from a design
/// (`cn1:launchpad-prototype -Dcn1.design=...`); without a design, one written by hand builds
/// the same way. Its class is the browser build's main class, so the application's own code
/// stays out of the bundle unless the prototype uses it.
///
/// The Maven goal is `cn1:launchpad-prototype`, the Gradle task `cn1LaunchpadPrototype`.
public final class LaunchpadPrototype {
    /// Where the prototypes are, relative to the Codename One project folder.
    public static final String DIR = "launchpad" + File.separator + "prototypes";
    /// The browser build in a prototype's folder.
    public static final String APP = "app.zip";
    /// The still picture inside the bundle, without its extension; BuildCloud looks for this name.
    static final String POSTER = "lp-poster";
    /// One date for every entry, early enough to mean nothing and late enough for the zip format:
    /// an unchanged app is then an unchanged file, and the build cloud answers a repeated upload
    /// with the one it has.
    private static final long NO_DATE = 315619200000L;

    private final Log log;

    public LaunchpadPrototype(Log log) {
        this.log = log;
    }

    /// The prototype's name: the one asked for, else one made from the design's file name.
    /// A name is a lower-case letter and up to 15 more letters or digits, since it becomes
    /// part of class, stylesheet and folder names.
    public static String name(String asked, String design) throws BuildException {
        if (asked != null && !asked.trim().isEmpty()) {
            String n = asked.trim();
            if (!n.matches("[a-z][a-z0-9]{0,15}")) {
                throw new BuildException("A prototype's name is a lower-case letter and up to 15 more letters"
                        + " or digits, like \"orbit\"; not \"" + n + "\".");
            }
            return n;
        }
        String file = design == null || design.contains("://")
                || design.matches("(www\\.)?figma\\.com/.*") ? ""
                : new File(design).getName();
        int dot = file.indexOf('.');
        StringBuilder sb = new StringBuilder();
        String stem = LaunchpadPublisher.asciiLower(dot > 0 ? file.substring(0, dot) : file);
        for (int i = 0; i < stem.length() && sb.length() < 16; i++) {
            char c = stem.charAt(i);
            if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9' && sb.length() > 0) {
                sb.append(c);
            }
        }
        return sb.length() == 0 ? "main" : sb.toString();
    }

    /// The simple name of a prototype's app class, the one Design Import gives it.
    public static String mainName(String name) {
        return "Prototype" + (char) (name.charAt(0) - 32) + name.substring(1);
    }

    /// A prototype's folder.
    public static File dir(File project, String name) {
        return new File(new File(project, DIR), name);
    }

    /// The Design Import command line that turns a design into this prototype.
    public static List<String> toolArguments(File project, String name, String design, String pkg, File links) {
        List<String> a = new ArrayList<String>(Arrays.asList("--prototype", name, "--project",
                project.getAbsolutePath(), "--design", design));
        if (pkg != null && !pkg.isEmpty()) {
            a.add("--package");
            a.add(pkg);
        }
        a.add("--out");
        a.add(dir(project, name).getAbsolutePath());
        if (links != null) {
            a.add("--links");
            a.add(links.getAbsolutePath());
        }
        return a;
    }

    /// Fails, before a build that would fail later and less clearly, when there is neither a
    /// design to make the prototype from nor a class for it.
    public static void requireApp(File project, String name, String pkg) throws BuildException {
        if (pkg == null || pkg.isEmpty()) {
            throw new BuildException("The project's settings name no codename1.packageName.");
        }
        String path = pkg.replace('.', '/') + "/" + mainName(name);
        if (!new File(project, "src/main/java/" + path + ".java").isFile()
                && !new File(project, "src/main/kotlin/" + path + ".kt").isFile()) {
            throw new BuildException("There is no " + pkg + "." + mainName(name) + " to build. Make it from a design"
                    + " with -Dcn1.design=<file or Figma link> (-Pcn1.design for Gradle): a Figma, Sketch, PSD, SVG"
                    + " or HTML design with the idea's screens. Or write that class, a Lifecycle that shows the"
                    + " prototype's first form.");
        }
    }

    /// The build settings that make the application's browser build produce the prototype.
    ///
    /// @param appMain the application's own `codename1.mainName`, whose class still carries the
    ///   build hint annotations, or null when the settings name none
    public static void configure(java.util.Map<Object, Object> settings, String name, String appMain) {
        settings.put("codename1.mainName", mainName(name));
        if (appMain != null && !appMain.trim().isEmpty()) {
            settings.put(AnnotationBuildHints.HINTS_MAIN_NAME, appMain.trim());
        }
        // Hardening runs on the build servers alone, and a local build of a hardened application is
        // refused. A prototype is there to be looked at, and the application keeps its setting.
        settings.put("codename1.arg.harden.level", "off");
        // The page seals the prototype off from every network, so there is nothing to proxy.
        settings.put("codename1.arg.javascript.inject_proxy", "false");
    }

    /// Keeps a browser build as the prototype's `app.zip`, with the start screen's picture.
    ///
    /// @return the file, ready for `cn1:launchpad-publish` or for the console's upload
    public File keep(File bundle, File project, String name) throws BuildException {
        File dir = dir(project, name);
        File app = new File(dir, APP);
        File poster = poster(dir);
        try {
            Files.createDirectories(dir.toPath());
            File part = new File(dir, APP + ".part");
            try (ZipFile in = new ZipFile(bundle);
                    ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(part.toPath()))) {
                if (in.getEntry("index.html") == null) {
                    throw new BuildException(bundle + " holds no index.html, so it is not a browser build of an app.");
                }
                byte[] buf = new byte[16384];
                for (Enumeration<? extends ZipEntry> e = in.entries(); e.hasMoreElements();) {
                    ZipEntry entry = e.nextElement();
                    if (entry.isDirectory() || entry.getName().startsWith(POSTER + ".")) {
                        continue;
                    }
                    entry(out, entry.getName());
                    try (InputStream data = in.getInputStream(entry)) {
                        for (int n = data.read(buf); n > -1; n = data.read(buf)) {
                            out.write(buf, 0, n);
                        }
                    }
                    out.closeEntry();
                }
                if (poster != null) {
                    LaunchpadPicture p = LaunchpadPicture.read(poster);
                    entry(out, POSTER + "." + p.extension());
                    out.write(p.bytes());
                    out.closeEntry();
                }
            }
            Files.move(part.toPath(), app.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new BuildException("Couldn't write " + app + ": " + e.getMessage(), e);
        }
        log.info("The prototype is " + app + " (" + (app.length() + 1023) / 1024 + " KB).");
        if (poster == null) {
            log.warn("It has no picture for the page to show before a visitor taps it. Put a phone screenshot, a PNG"
                    + " or a JPEG, in " + new File(dir, "shots") + " and run this again.");
        }
        return app;
    }

    private static void entry(OutputStream out, String name) throws IOException {
        ZipEntry e = new ZipEntry(name);
        e.setTime(NO_DATE);
        ((ZipOutputStream) out).putNextEntry(e);
    }

    /// Says what to do with a prototype that was just built.
    public void next(File project, String name) {
        if (unstyled(project, name)) {
            log.warn("The prototype has no styles: they are in " + new File(project, "src/main/css") + ", which this"
                    + " project does not compile. Set codename1.cssTheme=true in codenameone_settings.properties and run"
                    + " this again. If the application's look is a Designer theme.res, that would replace it, so make the"
                    + " prototype in a new project instead.");
        }
        File site = new File(project, LaunchpadPublisher.SITE_FILE);
        String goal = "cn1:launchpad-publish (cn1LaunchpadPublish for Gradle)";
        if (!site.isFile()) {
            log.info("Next: " + goal + " writes a launch page with it, " + LaunchpadPublisher.SITE_FILE + ".");
            return;
        }
        try {
            JSONObject spec = LaunchpadPublisher.read(site).getJSONObject("spec");
            String shown = LaunchpadUploads.shows(spec, name);
            log.info(shown != null ? "Next: " + goal + " puts it on the page (version " + shown + ")."
                    : spec.optString("prototype").isEmpty()
                    ? "Next: add \"prototype\": \"" + name + "\" to \"spec\" in " + site + ", then run " + goal + "."
                    : "Next: to compare it with \"" + spec.optString("prototype") + "\", add {\"key\": \"b\","
                            + " \"prototype\": \"" + name + "\"} to \"variants\" in " + site + ", then run " + goal + ".");
        } catch (BuildException e) {
            log.warn(e.getMessage());
        }
    }

    /// The prototypes that are built, in name order.
    static List<String> built(File project) {
        List<String> names = new ArrayList<String>();
        File[] dirs = new File(project, DIR).listFiles();
        for (int i = 0; dirs != null && i < dirs.length; i++) {
            if (new File(dirs[i], APP).isFile()) {
                names.add(dirs[i].getName());
            }
        }
        java.util.Collections.sort(names);
        return names;
    }

    /// A prototype's pictures: the screens in the design's order when Design Import made it,
    /// else what is in `shots`, by name.
    static List<File> shots(File dir) {
        List<File> out = new ArrayList<File>();
        File[] files = new File(dir, "shots").listFiles();
        for (int i = 0; files != null && i < files.length; i++) {
            if (files[i].isFile() && LaunchpadPicture.isPicture(files[i].getName())) {
                out.add(files[i]);
            }
        }
        java.util.Collections.sort(out);
        return out;
    }

    /// Whether an imported prototype's stylesheets are left out of the build.
    private static boolean unstyled(File project, String name) {
        java.util.Properties settings = new java.util.Properties();
        File file = new File(project, "codenameone_settings.properties");
        if (!file.isFile() || !new File(dir(project, name), "prototype.json").isFile()) {
            return false;
        }
        try (InputStream in = Files.newInputStream(file.toPath())) {
            settings.load(in);
        } catch (IOException e) {
            return false;
        }
        return settings.getProperty("codename1.cssTheme") == null;
    }

    /// The start screen's picture, else the first one, else null. A PNG or a JPEG: those are the
    /// two the launch page looks for in a bundle.
    private static File poster(File dir) {
        File manifest = new File(dir, "prototype.json");
        if (manifest.isFile()) {
            try {
                JSONObject o = new JSONObject(new String(Files.readAllBytes(manifest.toPath()), StandardCharsets.UTF_8));
                JSONArray screens = o.optJSONArray("screens");
                for (int i = 0; screens != null && i < screens.length(); i++) {
                    JSONObject s = screens.optJSONObject(i);
                    if (s != null && s.optString("name").equals(o.optString("start"))
                            && new File(dir, s.optString("shot")).isFile()) {
                        return new File(dir, s.optString("shot"));
                    }
                }
            } catch (IOException | JSONException e) {
                // A broken manifest costs the choice of the start screen, not the prototype: the
                // first picture by name stands in for it.
                return first(dir);
            }
        }
        return first(dir);
    }

    private static File first(File dir) {
        for (File shot : shots(dir)) {
            if (!LaunchpadPublisher.asciiLower(shot.getName()).endsWith(".webp")) {
                return shot;
            }
        }
        return null;
    }
}
