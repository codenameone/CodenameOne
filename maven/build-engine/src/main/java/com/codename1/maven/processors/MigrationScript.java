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
package com.codename1.maven.processors;

import com.codename1.maven.annotations.ProcessorContext;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/// A read-only view of one versioned migration script, as the build finds and
/// checks it ([MigrationGenerator#scan]). For tools that apply a module's
/// scripts somewhere else -- the database studio applies them to a scratch
/// database to learn the schema they produce.
public final class MigrationScript {
    private final String version;
    private final String vendor;
    private final String name;
    private final String text;

    private MigrationScript(String version, String vendor, String name, String text) {
        this.version = version;
        this.vendor = vendor;
        this.name = name;
        this.text = text;
    }

    /// Dotted version, `2026.05.21`.
    public String getVersion() { return version; }

    /// The engine directory the script is in (`sqlite`, `postgresql`, ...), or
    /// null for a script every engine runs.
    public String getVendor() { return vendor; }

    public String getName() { return name; }

    public String getText() { return text; }

    /// The module's versioned migration scripts (no undo scripts, callbacks or
    /// Java migrations), in version order. Problems go to `ctx` as errors,
    /// exactly as in a build.
    public static List<MigrationScript> scan(ProcessorContext ctx, boolean serverSide) {
        List<MigrationScript> out = new ArrayList<MigrationScript>();
        for (MigrationGenerator.Item item : MigrationGenerator.scan(ctx, serverSide)) {
            if (item.text != null && item.version != null && !item.undo && item.event == null) {
                out.add(new MigrationScript(item.version, item.dialect, item.scriptName, item.text));
            }
        }
        Collections.sort(out, new Comparator<MigrationScript>() {
            @Override
            public int compare(MigrationScript a, MigrationScript b) {
                return compareVersions(a.version, b.version);
            }
        });
        return out;
    }

    static int compareVersions(String a, String b) {
        String[] x = a.split("\\.");
        String[] y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            long p = i < x.length ? Long.parseLong(x[i]) : 0;
            long q = i < y.length ? Long.parseLong(y[i]) : 0;
            if (p != q) {
                return p < q ? -1 : 1;
            }
        }
        return 0;
    }
}
