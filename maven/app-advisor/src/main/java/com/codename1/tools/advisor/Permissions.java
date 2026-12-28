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
package com.codename1.tools.advisor;

import com.codename1.build.Log;
import com.codename1.build.shared.BuildHints;
import com.codename1.builders.AndroidPermissions;
import com.codename1.builders.ApplePermissions;
import com.codename1.builders.PermissionTrace;
import com.codename1.builders.WindowsPermissions;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/// What the application asks for on each platform, from the builders' own decisions.
final class Permissions {
    /// The reason of a permission only the merged manifest has.
    /// The place of what only the merged manifest has.
    static final String LAST_BUILD = "merged manifest of the last local build";
    static final String FROM_GRADLE = "A Gradle dependency";
    /// A call or a voice chat, which a page asks for what it needs.
    private static final String MEDIA = "|com/codename1/webrtc/WebRtc#openUserMedia";
    /// `{what the browser asks for, API that makes it ask, what it does}`.
    private static final String[][] BROWSER = {
        {"Camera", PermissionRules.reaches("camera") + MEDIA + "(\\(video\\))?", "Takes pictures and video."},
        {"Microphone", PermissionRules.reaches("microphone") + MEDIA + "(\\(audio\\))?", "Records sound."},
        {"Location", PermissionRules.reaches("location"), "Knows where the user is."},
        {"Notifications", "com/codename1/(ui/Display|ui/CN|push/Push|push/PushClient)#(registerPush|register)",
            "Shows notifications."},
        {"Bluetooth", "com/codename1/bluetooth/.*", "Talks to a device the user picks."},
    };

    /// The one resource a build reads its permissions from.
    private static final String SURFACES = "surfaces.json";

    private static final class ByPlace implements Comparator<Permission.Reason>, java.io.Serializable {
        private static final long serialVersionUID = 1L;

        @Override
        public int compare(Permission.Reason a, Permission.Reason b) {
            int c = a.where().compareTo(b.where());
            return c == 0 ? a.text().compareTo(b.text()) : c;
        }
    }

    private final Hints hints;
    private final ClassIndex index;
    private final Sources sources;
    private final List<Permission> entries = new ArrayList<Permission>();
    private final List<String> androidProblems = new ArrayList<String>();
    private final List<String> iosProblems = new ArrayList<String>();
    private final List<String> macProblems = new ArrayList<String>();
    private final List<String> reported = new ArrayList<String>();
    private final List<String> macNotes = new ArrayList<String>();
    private ApplePermissions.Result ios;

    private Permissions(Hints hints, ClassIndex index, Sources sources) {
        this.hints = hints;
        this.index = index;
        this.sources = sources;
    }

    static Permissions read(Project project, Hints hints, ClassIndex index, Sources sources, Log log)
            throws IOException {
        Permissions p = new Permissions(hints, index, sources);
        File merged = Files.createTempDirectory("cn1-advisor").toFile();
        try {
            merge(project, merged);
            String pkg = hints.setting("codename1.packageName");
            p.android(AndroidPermissions.analyze(merged, null, hints.all(), pkg == null ? "" : pkg, log));
            p.libraries(project.mergedManifest());
            Properties args = new Properties();
            args.putAll(hints.all());
            p.ios = ApplePermissions.ios(merged, null, args, pkg == null ? "" : pkg, log);
            p.apple(Target.IOS, p.ios);
            p.iosProblems.addAll(p.ios.messages());
            p.reported.addAll(p.ios.errors());
            if (p.ios.watch() != null) {
                p.apple(Target.WATCH, p.ios.watch());
                p.reported.addAll(p.ios.watch().errors());
            }
            if (p.ios.tv() != null) {
                p.apple(Target.TV, p.ios.tv());
            }
            ApplePermissions.Result mac = ApplePermissions.macos(merged, null, args, pkg == null ? "" : pkg, log);
            p.apple(Target.MAC, mac);
            p.macProblems.addAll(mac.messages());
            p.macNotes.addAll(mac.notes());
            p.windows();
            p.web();
        } finally {
            delete(merged);
        }
        return p;
    }

    /// Lays the application's classes and its libraries' out as one tree, as a build does.
    private static void merge(Project project, File into) throws IOException {
        for (File dir : project.classes()) {
            copyClasses(dir, into);
        }
        for (File lib : project.libraries()) {
            if (lib.isDirectory()) {
                copyClasses(lib, into);
                continue;
            }
            try (ZipFile zip = new ZipFile(lib)) {
                for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements();) {
                    ZipEntry entry = e.nextElement();
                    if (!entry.getName().endsWith(".class") && !SURFACES.equals(entry.getName()) || entry.getName().startsWith("META-INF/")) {
                        continue;
                    }
                    File out = new File(into, entry.getName());
                    if (!out.toPath().normalize().startsWith(into.toPath()) || out.exists()) {
                        continue;
                    }
                    Files.createDirectories(out.getParentFile().toPath());
                    try (InputStream in = zip.getInputStream(entry)) {
                        Files.copy(in, out.toPath());
                    }
                }
            }
        }
    }

    private static void copyClasses(File from, File into) throws IOException {
        File[] children = from.listFiles();
        if (children == null) {
            return;
        }
        Files.createDirectories(into.toPath());
        for (File f : children) {
            File to = new File(into, f.getName());
            if (f.isDirectory()) {
                copyClasses(f, to);
            } else if (f.getName().endsWith(".class") || SURFACES.equals(f.getName())) {
                Files.copy(f.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static void delete(File f) throws IOException {
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) {
                delete(c);
            }
        }
        Files.deleteIfExists(f.toPath());
    }

    private void android(AndroidPermissions.Result result) {
        androidProblems.addAll(result.problems());
        for (AndroidPermissions.Entry e : result.entries()) {
            List<Permission.Reason> why = reasons(e.causes());
            if (e.isFeature()) {
                boolean required = e.isRequired();
                add(new Permission(Target.ANDROID, "Feature", e.name(), Permission.Level.NORMAL,
                        required ? "Required" : "Optional",
                        required ? "Play hides the application from devices without it."
                                : "Play shows the application to devices without it.", "", why));
                continue;
            }
            String[] row = PermissionCatalog.android(e.name());
            add(new Permission(Target.ANDROID, "Permission", e.name(), Permission.Level.valueOf(row[1]),
                    e.maxSdkVersion() > 0 ? "Up to API " + e.maxSdkVersion() : "", row[2], row[3], why));
        }
    }

    /// Adds what the merged manifest of a local build has and the application did not ask for.
    private void libraries(File manifest) throws IOException {
        if (manifest == null) {
            return;
        }
        String text = new String(Files.readAllBytes(manifest.toPath()), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("<uses-permission(?:-sdk-23)?\\s[^>]*?android:name=\"([^\"]+)\"").matcher(text);
        TreeSet<String> names = new TreeSet<String>();
        while (m.find()) {
            names.add(m.group(1));
        }
        for (String name : names) {
            if (find(Target.ANDROID, name) == null) {
                String[] row = PermissionCatalog.android(name);
                add(new Permission(Target.ANDROID, "Permission", name, Permission.Level.valueOf(row[1]), "", row[2],
                        row[3], Collections.singletonList(new Permission.Reason(FROM_GRADLE,
                                LAST_BUILD))));
            }
        }
    }

    private void apple(Target target, ApplePermissions.Result result) {
        for (ApplePermissions.PurposeString s : result.purposeStrings().values()) {
            String[] row = PermissionCatalog.purposeString(s.key());
            add(new Permission(target, "Prompt", s.key(), Permission.Level.valueOf(row[1]), s.text(), row[2], row[3],
                    reasons(result.trace().causesOfEntry(s.key()))));
        }
        for (Map.Entry<String, String> e : result.entitlements().entrySet()) {
            String[] row = PermissionCatalog.entitlement(e.getKey());
            String value = e.getValue().replace('\n', ' ').trim();
            boolean off = "false".equals(value);
            add(new Permission(target, "Entitlement", e.getKey(),
                    off ? Permission.Level.NORMAL : Permission.Level.valueOf(row[1]), "true".equals(value) ? "" : value,
                    off ? "The build turns it off." : row[2], off ? "" : row[3],
                    reasons(result.trace().causesOfEntry(e.getKey()))));
        }
        for (String mode : result.backgroundModes()) {
            String[] row = PermissionCatalog.backgroundMode(mode);
            add(new Permission(target, "Background mode", mode, Permission.Level.valueOf(row[1]), "", row[2], row[3],
                    reasons(result.trace().causesOfEntry(mode))));
        }
    }

    private void windows() {
        if (!hints.on("windows.msix")) {
            return;
        }
        for (String c : WindowsPermissions.capabilities(hints.get(WindowsPermissions.CALENDAR_HINT, "false"))) {
            boolean calendar = c.endsWith(":appointments");
            add(new Permission(Target.WINDOWS, "Capability", c, Permission.Level.RESTRICTED, "",
                    calendar ? "Reads and adds appointments. The Microsoft Store asks why."
                            : "Runs as an ordinary desktop program. The Microsoft Store asks for one line that says why.",
                    calendar ? "Remove the hint." : "",
                    calendar ? hintReason(WindowsPermissions.CALENDAR_HINT) : hintReason("windows.msix")));
        }
    }

    private void web() {
        for (String[] row : BROWSER) {
            List<ClassIndex.Use> uses = index.find(row[1]);
            if ("Microphone".equals(row[0]) && hasSound()) {
                // The page opens a camera with its sound unless the application turns that off.
                uses.addAll(index.find("com/codename1/camera/Camera#open"));
            }
            if (!uses.isEmpty()) {
                List<Permission.Reason> why = new ArrayList<Permission.Reason>();
                why.add(reason(call(uses)));
                add(new Permission(Target.WEB, "Prompt", row[0], Permission.Level.PROMPT, "The browser words the question",
                        row[2] + " The page has to be served over https.", "Ask when the user opens the feature.", why));
            }
        }
    }

    /// Whether a camera is opened with its sound: it is, unless every call that sets it says false.
    private boolean hasSound() {
        String set = "com/codename1/camera/CameraSessionOptions#captureAudio";
        return !index.find(set).isEmpty() || index.find(set + "\\(false\\)").isEmpty();
    }

    /// The use that says most among some: the first call with a line, else the first use. One in a
    /// library does not stand for one in the application.
    static ClassIndex.Use call(List<ClassIndex.Use> uses) {
        ClassIndex.Use first = uses.get(0);
        for (ClassIndex.Use u : uses) {
            if (u.line > 0 && (u.library == null || first.library != null) && u.api.matches(".*#[a-z<].*")) {
                return u;
            }
        }
        return first;
    }

    private void add(Permission p) {
        entries.add(p);
    }

    private List<Permission.Reason> hintReason(String hint) {
        return Collections.singletonList(new Permission.Reason("Build hint " + hint, hints.where(hint)));
    }

    private Permission.Reason reason(ClassIndex.Use u) {
        return new Permission.Reason(readable(u.api), where(u));
    }

    private List<Permission.Reason> reasons(Collection<PermissionTrace.Cause> causes) {
        List<Permission.Reason> out = new ArrayList<Permission.Reason>();
        for (PermissionTrace.Cause c : causes) {
            if (c.hint() != null) {
                out.addAll(hintReason(BuildHints.strip(c.hint())));
                continue;
            }
            ClassIndex.Use u = c.from() == null ? null : index.nearest(c.from(), c.api());
            out.add(new Permission.Reason(readable(c.api()), u == null ? file(c.from()) : where(u)));
        }
        // The scan follows the order the file system lists the classes in.
        Collections.sort(out, new ByPlace());
        return out;
    }

    /// The file of a class that names a type without using it on a line, as one that implements it does.
    private String file(String from) {
        if (from == null) {
            return "";
        }
        ClassIndex.Use any = index.anyIn(from);
        String path = any == null || any.library != null ? null : sources.pathOf(any.from, any.sourceFile);
        return path == null ? from.replace('/', '.') : path;
    }

    /// `com/x/Type#member` as `Type.member`.
    static String readable(String api) {
        return api.replace(ClassIndex.HERE, "").replaceAll("\\((audio|video)\\)$", "").substring(api.lastIndexOf('/') + 1).replace('#', '.').replace('$', '.');
    }

    /// `path:line` of a use, or the library and class it is in.
    String where(ClassIndex.Use u) {
        return where(u, sources);
    }

    static String where(ClassIndex.Use u, Sources sources) {
        String cls = u.from.replace('/', '.');
        if (u.library != null) {
            return u.library + " (" + cls + ')';
        }
        String path = sources.pathOf(u.from, u.sourceFile);
        return path == null ? cls : u.line > 0 ? path + ':' + u.line : path;
    }

    /// The entry with this name on `target`, or null.
    Permission find(Target target, String name) {
        for (Permission p : entries) {
            if (p.target() == target && p.name().equals(name)) {
                return p;
            }
        }
        return null;
    }

    List<Permission> all() {
        return Collections.unmodifiableList(entries);
    }

    /// What an iOS build reports as an error and then goes on.
    List<String> reported() {
        return Collections.unmodifiableList(reported);
    }

    /// What the settings of the Mac build ask for and do not get.
    List<String> macNotes() {
        return Collections.unmodifiableList(macNotes);
    }

    /// The iOS decision, for the rules on its texts.
    ApplePermissions.Result ios() {
        return ios;
    }

    List<String> androidProblems() {
        return androidProblems;
    }

    List<String> iosProblems() {
        return iosProblems;
    }

    List<String> macProblems() {
        return macProblems;
    }
}
