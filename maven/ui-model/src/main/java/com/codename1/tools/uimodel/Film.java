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
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import javax.imageio.ImageIO;

/// What `DumpForm` filmed of one action: a picture and a model for every few frames, and what it
/// found wrong with the animation. Its format is described there.
final class Film {
    /// Animation time between two pictures.
    static final int BEAT = 48;
    /// And between two that are looked at.
    static final int STEP = 16;

    /// Something that is wrong with an animation.
    static final class Problem {
        static final String LAID_OUT = "laid-out";
        static final String NOTHING = "nothing-to-animate";
        static final String CORNER = "from-corner";

        final String kind;
        final int ms;
        final String component;
        /// The class, its source file and the line that did it, or empty and 0.
        final String cls;
        final String file;
        final int line;
        final String what;

        Problem(String[] f) {
            kind = f[1];
            ms = FormModel.number(f[2]);
            component = f[3];
            cls = "-".equals(f[4]) ? "" : f[4];
            file = "-".equals(f[5]) ? "" : f[5];
            line = FormModel.number(f[6]);
            what = f[7];
        }

        /// Which of those of the same kind it is in its film.
        private int nth;

        /// What it is from one run to the next. Lines move and labels are reworded, so neither is in it.
        String key() {
            return like() + (nth == 0 ? "" : " " + nth);
        }

        private String like() {
            int type = component.indexOf(' ');
            return kind + " " + (type < 0 || component.startsWith("#", type + 1) ? component
                    : component.substring(0, type)) + " " + cls;
        }

        private boolean isSame(Problem p) {
            return kind.equals(p.kind) && component.equals(p.component) && cls.equals(p.cls);
        }

        /// Common, and often meant: something to know about and not a fault.
        boolean isHint() {
            return CORNER.equals(kind);
        }

        /// Whether only a release that says who laid something out can find it.
        boolean needsTrace() {
            return LAID_OUT.equals(kind) || NOTHING.equals(kind);
        }
    }

    final File dir;
    /// When the last thing moved.
    int end;
    /// Whether it was still moving when it was cut.
    boolean cut;
    boolean trace;
    final TreeSet<Integer> frames = new TreeSet<Integer>();
    /// The transitions that were played, in words.
    final Set<String> played = new LinkedHashSet<String>();
    final List<Problem> problems = new ArrayList<Problem>();

    private Film(File dir) {
        this.dir = dir;
    }

    /// The film in `dir`, or null when there is none.
    static Film read(File dir) throws IOException {
        File list = new File(dir, "film.tsv");
        if (!list.isFile()) {
            return null;
        }
        Film film = new Film(dir);
        for (String line : new String(Files.readAllBytes(list.toPath()), StandardCharsets.UTF_8).split("\r?\n")) {
            String[] f = line.split("\t", -1);
            if ("END".equals(f[0]) && f.length > 2) {
                film.end = FormModel.number(f[1]);
                film.cut = "cut".equals(f[2]);
            } else if ("TRACE".equals(f[0]) && f.length > 1) {
                film.trace = "1".equals(f[1]);
            } else if ("FRAME".equals(f[0]) && f.length > 1) {
                film.frames.add(Integer.valueOf(FormModel.number(f[1])));
            } else if ("PLAYED".equals(f[0]) && f.length > 1) {
                film.played.add(f[1]);
            } else if ("PROBLEM".equals(f[0]) && f.length > 7) {
                Problem p = new Problem(f);
                for (Problem q : film.problems) {
                    p.nth += q.like().equals(p.like()) ? 1 : 0;
                }
                film.problems.add(p);
            }
        }
        if (film.frames.isEmpty()) {
            throw new IOException(list + " has no frames");
        }
        return film;
    }

    /// The keys of the problems here that `before` has too. One with the same text goes first: of two labels,
    /// the one that was wrong is not to stand for the other.
    Set<String> known(Film before) {
        Set<String> out = new LinkedHashSet<String>();
        List<Problem> left = new ArrayList<Problem>(before.problems);
        for (int pass = 0; pass < 2; pass++) {
            for (Problem p : problems) {
                for (Problem q : left) {
                    if (!out.contains(p.key()) && (pass == 0 ? p.isSame(q) : p.like().equals(q.like()))) {
                        out.add(p.key());
                        left.remove(q);
                        break;
                    }
                }
            }
        }
        return out;
    }

    String length() {
        return cut ? "over " + end + " ms" : end + " ms";
    }

    /// The frame that is on the screen at `ms`.
    int at(int ms) {
        Integer f = frames.floor(Integer.valueOf(ms));
        return f == null ? frames.first().intValue() : f.intValue();
    }

    private File file(int frame, String extension) {
        return new File(dir, String.format(java.util.Locale.ROOT, "%04d", Integer.valueOf(frame)) + extension);
    }

    File picture(int frame) {
        return file(frame, ".png");
    }

    BufferedImage image(int frame) throws IOException {
        BufferedImage img = ImageIO.read(picture(frame));
        if (img == null) {
            throw new IOException("not a picture: " + picture(frame));
        }
        return img;
    }

    /// The picture of a layout that showed for a moment in the middle, or null.
    File flash(Problem p) {
        File f = new File(dir, "flash-" + String.format(java.util.Locale.ROOT, "%04d", Integer.valueOf(p.ms)) + ".png");
        return Problem.LAID_OUT.equals(p.kind) && f.isFile() ? f : null;
    }

    /// The components at a frame, or null for one of a form transition, which is between two forms.
    FormModel model(int frame, Collection<String> ignoring) throws IOException {
        File f = file(frame, ".tsv");
        if (!f.isFile()) {
            return null;
        }
        FormModel m = FormModel.read(f);
        for (String label : ignoring) {
            m.ignore(label);
        }
        return m;
    }
}
