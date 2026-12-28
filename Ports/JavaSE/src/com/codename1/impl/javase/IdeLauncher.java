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
package com.codename1.impl.javase;

import com.codename1.project.ProjectLayout;
import com.codename1.project.ProjectLayouts;
import java.awt.Desktop;
import java.io.File;
import java.io.FileFilter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Opens a file of the developer's project in their IDE, at a line. The Component Inspector and
 * the App Advisor use it.
 */
public final class IdeLauncher {
    private IdeLauncher() {
    }

    /**
     * Opens {@code file} at {@code line}. The IDE is the one whose directory ({@code .idea},
     * {@code .vscode}, {@code nbproject}) is in the project or in a directory above it, else the
     * first that is installed. When none can be started, {@link Desktop} opens the file without
     * the line. {@code -Dcodename1.ide.command} names another, with {@code {file}} and
     * {@code {line}} in it. A directory or a picture goes to {@link Desktop}.
     *
     * @return whether anything was started
     */
    public static boolean open(File file, int line) {
        if (isText(file)) {
            String override = System.getProperty("codename1.ide.command");
            if (override != null && !override.trim().isEmpty() && runIdeTemplate(override, file, line)) {
                return true;
            }
            String chosen = ide(findProjectRoot(file));
            if (chosen != null && launch(chosen, file, line)) {
                return true;
            }
            if (chosen == null && (launch("idea", file, line) || launch("vscode", file, line)
                    || launch("netbeans", file, line))) {
                return true;
            }
        }
        try {
            // Without an application for the type, the directory at least shows where it is.
            try {
                Desktop.getDesktop().open(file);
            } catch (IOException ex) {
                Desktop.getDesktop().open(file.getParentFile());
            }
            return true;
        } catch (IOException | RuntimeException ex) {
            ex.printStackTrace();
        }
        return false;
    }

    private static boolean isText(File file) {
        return file.isFile() && !file.getName().matches("(?i).*\\.(png|jpe?g|gif|mp4|mov|m4v|jar)");
    }

    /** The IDE a directory or the nearest one above it belongs to, or null. */
    static String ide(File root) {
        for (File dir = root; dir != null; dir = dir.getParentFile()) {
            if (new File(dir, ".idea").isDirectory() || hasFileWithExtension(dir, ".iml")) {
                return "idea";
            }
            // The home directory has a .vscode of its own, with the extensions.
            if (new File(dir, ".vscode").isDirectory() && !dir.equals(new File(System.getProperty("user.home", "")))) {
                return "vscode";
            }
            if (new File(dir, "nbproject").isDirectory()) {
                return "netbeans";
            }
        }
        // Eclipse has no command line that goes to a line.
        return null;
    }

    private static boolean launch(String ide, File file, int line) {
        if ("idea".equals(ide)) {
            return tryLaunch(intellijLaunchers(), new String[] {"--line", "{line}", "{file}"}, file, line);
        }
        if ("vscode".equals(ide)) {
            return tryLaunch(vscodeLaunchers(), new String[] {"-g", "{file}:{line}"}, file, line);
        }
        return tryLaunch(netbeansLaunchers(), new String[] {"--open", "{file}:{line}"}, file, line);
    }

    /**
     * Walks up from {@code start} looking for the project root, identified by a {@code pom.xml}
     * or any of the IDE marker directories. Returns {@code null} when no marker is found.
     */
    private static File findProjectRoot(File start) {
        // The top of the build (the Maven multi-module root, the Gradle root
        // project, the Ant project) is where an IDE keeps .idea, .vscode or
        // nbproject; the nearest pom.xml of a Maven file is common/'s, one
        // level too deep to see them.
        ProjectLayout layout = ProjectLayouts.detect(start);
        if (layout != null) {
            return layout.rootDir();
        }
        File dir = start.isDirectory() ? start : start.getParentFile();
        while (dir != null) {
            if (new File(dir, "pom.xml").isFile()
                    || new File(dir, ".idea").isDirectory()
                    || new File(dir, ".vscode").isDirectory()
                    || new File(dir, "nbproject").isDirectory()
                    || new File(dir, ".project").isFile()
                    || hasFileWithExtension(dir, ".iml")) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return null;
    }

    private static boolean hasFileWithExtension(File dir, final String ext) {
        File[] matches = dir.listFiles(new FileFilter() {
            @Override
            public boolean accept(File pathname) {
                return pathname.isFile() && pathname.getName().endsWith(ext);
            }
        });
        return matches != null && matches.length > 0;
    }

    private static boolean tryLaunch(List<String> candidates, String[] argsTemplate, File file, int line) {
        for (String c : candidates) {
            File resolved = resolveLauncher(c);
            if (resolved == null) {
                continue;
            }
            List<String> cmd = new ArrayList<String>();
            cmd.add(resolved.getAbsolutePath());
            for (String t : argsTemplate) {
                cmd.add(t.replace("{file}", file.getAbsolutePath())
                         .replace("{line}", String.valueOf(line)));
            }
            try {
                new ProcessBuilder(cmd).inheritIO().start();
                return true;
            } catch (IOException ignored) {
                // Try the next candidate.
            }
        }
        return false;
    }

    private static boolean runIdeTemplate(String template, File file, int line) {
        String expanded = template.replace("{file}", file.getAbsolutePath())
                                  .replace("{line}", String.valueOf(line));
        List<String> tokens = splitCommandLine(expanded);
        if (tokens.isEmpty()) {
            return false;
        }
        try {
            new ProcessBuilder(tokens).inheritIO().start();
            return true;
        } catch (IOException ex) {
            ex.printStackTrace();
            return false;
        }
    }

    private static List<String> splitCommandLine(String s) {
        // Minimal shell-style splitter: respects single and double quotes, treats backslash as
        // an escape inside double quotes. Sufficient for paths with spaces on macOS/Linux/Windows.
        List<String> out = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        boolean inSingle = false, inDouble = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (inSingle) {
                if (ch == '\'') { inSingle = false; } else { cur.append(ch); }
            } else if (inDouble) {
                if (ch == '\\' && i + 1 < s.length()) { cur.append(s.charAt(++i)); }
                else if (ch == '"') { inDouble = false; }
                else { cur.append(ch); }
            } else if (ch == '\'') {
                inSingle = true;
            } else if (ch == '"') {
                inDouble = true;
            } else if (Character.isWhitespace(ch)) {
                if (cur.length() > 0) { out.add(cur.toString()); cur.setLength(0); }
            } else {
                cur.append(ch);
            }
        }
        if (cur.length() > 0) {
            out.add(cur.toString());
        }
        return out;
    }

    private static File resolveLauncher(String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        File f = new File(name);
        if (f.isAbsolute()) {
            return f.canExecute() ? f : null;
        }
        String path = System.getenv("PATH");
        if (path == null) {
            return null;
        }
        boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
        String[] exts = windows ? new String[] {"", ".exe", ".cmd", ".bat"} : new String[] {""};
        for (String dir : path.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
            for (String ext : exts) {
                File candidate = new File(dir, name + ext);
                if (candidate.isFile() && candidate.canExecute()) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private static List<String> intellijLaunchers() {
        // Tried in order. Includes Toolbox-managed scripts and stock app-bundle launcher paths
        // so cn1 simulator can find the IDE even when its CLI shim isn't on PATH (common on
        // macOS GUI sessions).
        List<String> out = new ArrayList<String>();
        out.add("idea");
        out.add("idea-ce");
        out.add("idea-ultimate");
        out.add("studio");
        String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
        String home = System.getProperty("user.home", "");
        if (os.contains("mac")) {
            out.add(home + "/Library/Application Support/JetBrains/Toolbox/scripts/idea");
            out.add(home + "/Library/Application Support/JetBrains/Toolbox/scripts/studio");
            // Toolbox installs to the home directory.
            for (String apps : new String[] {"/Applications", home + "/Applications"}) {
                out.add(apps + "/IntelliJ IDEA.app/Contents/MacOS/idea");
                out.add(apps + "/IntelliJ IDEA CE.app/Contents/MacOS/idea");
                out.add(apps + "/IntelliJ IDEA Community Edition.app/Contents/MacOS/idea");
                out.add(apps + "/IntelliJ IDEA Ultimate.app/Contents/MacOS/idea");
                out.add(apps + "/Android Studio.app/Contents/MacOS/studio");
            }
        } else if (os.contains("win")) {
            String localAppData = System.getenv("LOCALAPPDATA");
            if (localAppData != null) {
                out.add(localAppData + "\\JetBrains\\Toolbox\\scripts\\idea.cmd");
                out.add(localAppData + "\\JetBrains\\Toolbox\\scripts\\studio.cmd");
            }
        } else {
            out.add(home + "/.local/share/JetBrains/Toolbox/scripts/idea");
            out.add(home + "/.local/share/JetBrains/Toolbox/scripts/studio");
            out.add("/snap/bin/intellij-idea-community");
            out.add("/snap/bin/intellij-idea-ultimate");
            out.add("/snap/bin/android-studio");
        }
        return out;
    }

    private static List<String> vscodeLaunchers() {
        List<String> out = new ArrayList<String>();
        out.add("code");
        out.add("code-insiders");
        out.add("cursor");
        out.add("codium");
        String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
        if (os.contains("mac")) {
            out.add("/Applications/Visual Studio Code.app/Contents/Resources/app/bin/code");
            out.add("/Applications/Visual Studio Code - Insiders.app/Contents/Resources/app/bin/code");
            out.add("/Applications/Cursor.app/Contents/Resources/app/bin/code");
            out.add("/Applications/VSCodium.app/Contents/Resources/app/bin/codium");
        } else if (os.contains("win")) {
            String localAppData = System.getenv("LOCALAPPDATA");
            if (localAppData != null) {
                out.add(localAppData + "\\Programs\\Microsoft VS Code\\bin\\code.cmd");
                out.add(localAppData + "\\Programs\\Microsoft VS Code Insiders\\bin\\code-insiders.cmd");
                out.add(localAppData + "\\Programs\\cursor\\resources\\app\\bin\\code.cmd");
            }
        } else {
            out.add("/usr/share/code/bin/code");
            out.add("/snap/bin/code");
        }
        return out;
    }

    private static List<String> netbeansLaunchers() {
        List<String> out = new ArrayList<String>();
        out.add("netbeans");
        String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
        if (os.contains("mac")) {
            File apps = new File("/Applications");
            File[] children = apps.exists() ? apps.listFiles() : null;
            if (children != null) {
                for (File c : children) {
                    if (c.getName().startsWith("NetBeans") || c.getName().startsWith("Apache NetBeans")) {
                        File launcher = new File(c, "Contents/MacOS/netbeans");
                        if (launcher.isFile()) {
                            out.add(launcher.getAbsolutePath());
                        }
                    }
                }
            }
        } else if (os.contains("win")) {
            String programFiles = System.getenv("ProgramFiles");
            if (programFiles != null) {
                out.add(programFiles + "\\NetBeans\\bin\\netbeans64.exe");
                out.add(programFiles + "\\NetBeans\\bin\\netbeans.exe");
            }
        } else {
            out.add("/usr/local/netbeans/bin/netbeans");
            out.add("/snap/bin/netbeans");
        }
        return out;
    }
}
