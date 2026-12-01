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
package com.codename1.tools.codemodel;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.TreeMap;

/// Line churn per week and module from `git log --numstat`, the material of the
/// "how has this code been changing" chart.
final class History {
    private static final long WEEK_SECONDS = 7L * 24 * 3600;

    private History() {
    }

    /// The last `weeks` weeks of churn under `root`, oldest week first.
    static String churn(File root, int weeks) throws IOException {
        weeks = Math.max(1, weeks);
        String prefix = Git.run(root, "rev-parse", "--show-prefix").trim();
        String log = Git.run(root, "-c", "core.quotePath=false", "log", "--since=" + weeks + ".weeks",
                "--numstat", "--no-renames", "--format=@%ct", "--", ".");
        long now = System.currentTimeMillis() / 1000;
        // module -> per-week [added, deleted]
        Map<String, long[][]> byModule = new TreeMap<String, long[][]>();
        int[] commitsPerWeek = new int[weeks];
        int week = -1;
        for (String l : Git.lines(log, '\n')) {
            if (l.startsWith("@")) {
                long t = Long.parseLong(l.substring(1).trim());
                week = weeks - 1 - (int) ((now - t) / WEEK_SECONDS);
                if (week >= 0 && week < weeks) {
                    commitsPerWeek[week]++;
                }
                continue;
            }
            String[] parts = l.split("\t");
            if (parts.length < 3 || week < 0 || week >= weeks || "-".equals(parts[0])) {
                continue;
            }
            String path = parts[2].startsWith(prefix) ? parts[2].substring(prefix.length()) : parts[2];
            if (ProjectScanner.languageOf(path) == null) {
                continue;
            }
            String module = ProjectScanner.moduleOf(path);
            long[][] series = byModule.get(module.length() == 0 ? "(root)" : module);
            if (series == null) {
                series = new long[weeks][2];
                byModule.put(module.length() == 0 ? "(root)" : module, series);
            }
            series[week][0] += Long.parseLong(parts[0]);
            series[week][1] += Long.parseLong(parts[1]);
        }
        StringBuilder sb = new StringBuilder();
        Json.Writer w = new Json.Writer(sb);
        w.beginObject();
        w.name("weeks").value(weeks);
        w.name("commits").beginArray();
        for (int c : commitsPerWeek) {
            w.value(c);
        }
        w.endArray();
        w.name("modules").beginArray();
        for (Map.Entry<String, long[][]> e : byModule.entrySet()) {
            w.beginObject();
            w.name("n").value(e.getKey());
            w.name("add").beginArray();
            for (long[] wk : e.getValue()) {
                w.value(wk[0]);
            }
            w.endArray();
            w.name("del").beginArray();
            for (long[] wk : e.getValue()) {
                w.value(wk[1]);
            }
            w.endArray();
            w.endObject();
        }
        w.endArray();
        w.endObject();
        return sb.toString();
    }
}
