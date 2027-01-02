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
package com.codename1.tools.uimodel;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;

/// One side of a comparison: the directory `UiShots` writes, with a directory per size and
/// mode (`phone-light`) and `screens.tsv` naming every screen.
///
/// A directory of `.png` and `.tsv` pairs with no `screens.tsv`, as the simulator's
/// `sim_screen_capture` writes, is a capture of whatever screens it holds, in the one
/// variant `current`.
final class Capture {
    static final String OK = "ok";
    /// What `ignored` has for the first screen, whatever its class.
    private static final String FIRST = "";

    /// A screen this side knows of.
    static final class Screen {
        /// `start`, `form`, `flow` or `mark`.
        final String source;
        /// The form's class or the flow's file.
        final String origin;
        /// `ok`, or why there is no picture.
        final String state;

        Screen(String source, String origin, String state) {
            this.source = source;
            this.origin = origin;
            this.state = state;
        }

        /// A form with no constructor the capture can call: only a flow reaches it.
        boolean needsFlow() {
            return "form".equals(source) && state.startsWith("(needs ");
        }

        /// A form that was asked for by name and is not in this revision.
        boolean isAbsent() {
            return "form".equals(source) && state.equals("java.lang.ClassNotFoundException: " + origin);
        }

        /// The capture stopped before it got here, which says nothing about this screen.
        boolean isLost() {
            return state.startsWith("not captured");
        }

        /// The application blocked its EDT on this screen until the capture gave up.
        boolean isStuck() {
            return state.startsWith("the application is stuck");
        }

        /// Why there is no picture, without what is not the same twice: the line numbers another
        /// revision moves, the `Session@6d06d69c` of an object that has no name, and the directory
        /// the application was given for its files.
        String failure() {
            return state.replaceAll(":-?\\d+\\)", ")").replaceAll("@[0-9a-f]{1,8}\\b", "@")
                    .replaceAll("\\.cn1-dumpform-\\d+", ".cn1-dumpform");
        }
    }

    final File dir;
    final List<String> variants = new ArrayList<String>();
    final Map<String, Screen> screens = new LinkedHashMap<String, Screen>();
    private final boolean flat;
    /// By the class of a form, what to leave out of it.
    private Map<String, Set<String>> ignored = Collections.emptyMap();

    Capture(File dir) throws IOException {
        this.dir = dir;
        File list = new File(dir, "screens.tsv");
        flat = !list.isFile();
        if (flat) {
            variants.add("current");
            for (File f : sorted(dir)) {
                String n = f.getName();
                if (n.endsWith(".png")) {
                    String name = n.substring(0, n.length() - 4);
                    screens.put(name, new Screen("mark", "", OK));
                }
            }
            if (screens.isEmpty()) {
                throw new IOException("no capture in " + dir + ": it has neither a screens.tsv nor a picture");
            }
            return;
        }
        for (File f : sorted(dir)) {
            // UiShots keeps its compiled tools beside the pictures.
            if (f.isDirectory() && (f.getName().endsWith("-light") || f.getName().endsWith("-dark"))) {
                variants.add(f.getName());
            }
        }
        for (String line : new String(Files.readAllBytes(list.toPath()), StandardCharsets.UTF_8).split("\n")) {
            String[] f = line.split("\t", 4);
            if (f.length == 4) {
                screens.put(f[0], new Screen(f[1], f[2], f[3].trim()));
            }
        }
    }

    /// Phone before desktop and light before dark would need the settings; the order the
    /// names sort in reversed gives exactly that for the defaults, and is stable for any.
    private static File[] sorted(File dir) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) {
            throw new IOException("no capture in " + dir);
        }
        Arrays.sort(files);
        List<File> l = new ArrayList<File>(Arrays.asList(files));
        java.util.Collections.sort(l, new java.util.Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return rank(b.getName()).compareTo(rank(a.getName()));
            }
        });
        return l.toArray(new File[0]);
    }

    private static String rank(String name) {
        int dash = name.lastIndexOf('-');
        return dash < 0 ? name : name.substring(0, dash) + "-" + (name.endsWith("-light") ? "z" : name.substring(dash));
    }

    private File file(String screen, String variant, String extension) {
        return new File(flat ? dir : new File(dir, variant), screen + extension);
    }

    /// The screen as it came out in one size and mode: the list has one reason for all of
    /// them, and beside each missing picture is its own.
    Screen in(String variant, String screen) throws IOException {
        Screen all = screens.get(screen);
        File own = file(screen, variant, ".error.txt");
        if (has(screen, variant)) {
            return new Screen(all.source, all.origin, OK);
        }
        if (!own.isFile()) {
            return OK.equals(all.state) ? new Screen(all.source, all.origin, "not captured in " + variant) : all;
        }
        String[] lines = new String(Files.readAllBytes(own.toPath()), StandardCharsets.UTF_8).split("\r?\n");
        return new Screen(all.source, all.origin, lines.length == 0 ? "" : lines[0].trim());
    }

    /// The sizes and modes there is a picture and a model of `screen` in.
    List<String> captured(String screen) {
        List<String> out = new ArrayList<String>();
        for (String v : variants) {
            if (has(screen, v)) {
                out.add(v);
            }
        }
        return out;
    }

    /// Whether a screen is missing for a reason that need not repeat itself.
    boolean isIncomplete() throws IOException {
        for (String screen : screens.keySet()) {
            for (String variant : variants) {
                Screen s = in(variant, screen);
                if (s.isLost() || s.isStuck()) {
                    return true;
                }
            }
        }
        return false;
    }

    boolean has(String screen, String variant) {
        return file(screen, variant, ".png").isFile() && file(screen, variant, ".tsv").isFile();
    }

    /// What was filmed on the way to the screen, or null.
    Film film(String screen, String variant) throws IOException {
        return Film.read(file(screen, variant, ".film"));
    }

    File picture(String screen, String variant) {
        return file(screen, variant, ".png");
    }

    BufferedImage image(String screen, String variant) throws IOException {
        BufferedImage img = ImageIO.read(picture(screen, variant));
        if (img == null) {
            throw new IOException("not a picture: " + picture(screen, variant));
        }
        return img;
    }

    FormModel model(String screen, String variant) throws IOException {
        FormModel m = FormModel.read(file(screen, variant, ".tsv"));
        if (!isOfFlow(screen)) {
            ignore(m, ignored.get(m.root.cls));
            ignore(m, isFirst(screen) ? ignored.get(FIRST) : null);
        }
        return m;
    }

    private static void ignore(FormModel m, Set<String> labels) {
        for (String label : labels == null ? Collections.<String>emptySet() : labels) {
            m.ignore(label);
        }
    }

    private boolean isFirst(String screen) {
        Screen s = screens.get(screen);
        return s != null && "start".equals(s.source);
    }

    private boolean isOfFlow(String screen) {
        Screen s = screens.get(screen);
        return s != null && "flow".equals(s.source);
    }

    /// What a flow says to ignore on a form holds for that form when it is shown by itself as well, or is
    /// the first of the application: it has the same "7 days left". Not in the shots of another flow, and
    /// not for a class no screen is named after: with `new Form("Orders")` all screens can be one class,
    /// and what is ignored on one is a change on the next. The first screen can be one of those all the
    /// same: what a flow ignores before its first step is said of that screen.
    ///
    /// @param every whether each form was to be captured, or only some: then the first screen can be of
    ///     one that is not among them, and its class is taken for it when it is the application's own
    /// @param captures of one comparison; null for none
    static void shareIgnored(boolean every, Capture... captures) throws IOException {
        Map<String, Set<String>> all = new HashMap<String, Set<String>>();
        all.put(FIRST, new LinkedHashSet<String>());
        for (Capture c : captures) {
            for (Map.Entry<String, Screen> e : c == null ? Collections.<String, Screen>emptyMap().entrySet()
                    : c.screens.entrySet()) {
                Screen s = e.getValue();
                FormModel first = !every && "start".equals(s.source) ? c.any(e.getKey()) : null;
                String cls = first == null ? s.origin : first.root.cls;
                if (("form".equals(s.source) || first != null && !cls.startsWith("com.codename1."))
                        && !all.containsKey(cls)) {
                    all.put(cls, new LinkedHashSet<String>());
                }
            }
        }
        for (Capture c : captures) {
            for (String name : c == null ? Collections.<String>emptySet() : c.screens.keySet()) {
                FormModel m = c.isOfFlow(name) ? c.any(name) : null;
                if (m != null && m.first) {
                    all.get(FIRST).addAll(m.ignoring);
                }
                if (m != null && all.containsKey(m.root.cls)) {
                    all.get(m.root.cls).addAll(m.ignoring);
                }
            }
        }
        for (Capture c : captures) {
            if (c != null) {
                c.ignored = all;
            }
        }
    }

    /// The screen in the first size it was captured in, or null.
    private FormModel any(String screen) throws IOException {
        for (String v : variants) {
            if (has(screen, v)) {
                return model(screen, v);
            }
        }
        return null;
    }
}
