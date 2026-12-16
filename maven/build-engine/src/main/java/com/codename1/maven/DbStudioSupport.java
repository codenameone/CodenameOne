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
package com.codename1.maven;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/// What the Maven and Gradle database goals share: the analyzer artifact, the
/// JDBC driver an URL needs, and the analyzer's command line.
///
/// The analyzer (`codenameone-db-model`) and the drivers are resolved when a
/// goal runs and never declared as plugin dependencies: Maven resolves a
/// plugin's whole class path before its first goal, so every project's first
/// build would download them (see `scripts/check-first-build-footprint.py`).
public final class DbStudioSupport {
    /// `com.codenameone:<this>`, at the plugin's own version.
    public static final String ANALYZER_ARTIFACT = "codenameone-db-model";
    public static final String ANALYZER_MAIN = "com.codename1.tools.dbmodel.DbModelCLI";

    private static final String[][] DRIVERS = {
        // URL prefix, groupId, artifactId, version. SQLite ships with the analyzer.
        {"jdbc:postgresql:", "org.postgresql", "postgresql", "42.7.4"},
        {"jdbc:mariadb:", "org.mariadb.jdbc", "mariadb-java-client", "3.4.1"},
        {"jdbc:mysql:", "com.mysql", "mysql-connector-j", "9.1.0"},
        {"jdbc:sqlserver:", "com.microsoft.sqlserver", "mssql-jdbc", "12.8.1.jre8"},
        {"jdbc:oracle:", "com.oracle.database.jdbc", "ojdbc8", "23.5.0.24.07"},
    };

    private DbStudioSupport() {
    }

    /// `{groupId, artifactId, version}` of the driver `url` needs, or null when
    /// the analyzer already carries it (SQLite) or the URL is not one we know.
    public static String[] driverFor(String url) {
        if (url == null) {
            return null;
        }
        for (String[] d : DRIVERS) {
            if (url.regionMatches(true, 0, d[0], 0, d[0].length())) {
                return new String[]{d[1], d[2], d[3]};
            }
        }
        return null;
    }

    /// The analyzer's arguments for one module.
    ///
    /// @param command `findings` (the gate) or `analyze` (the whole model)
    /// @param failOn `error`, `warning`, `info` or `never`
    public static List<String> arguments(String command, File classes, List<String> compileClasspath, File projectDir,
                                         String dialects, String url, String user, String failOn, File out) {
        List<String> args = new ArrayList<String>();
        args.add(command);
        args.add("--classes");
        args.add(classes.getAbsolutePath());
        StringBuilder cp = new StringBuilder();
        for (String element : compileClasspath) {
            if (cp.length() > 0) {
                cp.append(File.pathSeparatorChar);
            }
            cp.append(element);
        }
        if (cp.length() > 0) {
            args.add("--classpath");
            args.add(cp.toString());
        }
        if (projectDir != null) {
            args.add("--project");
            args.add(projectDir.getAbsolutePath());
        }
        if (dialects != null && dialects.trim().length() > 0) {
            args.add("--dialects");
            args.add(dialects.trim());
        }
        if (url != null && url.trim().length() > 0) {
            args.add("--url");
            args.add(url.trim());
        }
        if (user != null && user.length() > 0) {
            args.add("--user");
            args.add(user);
        }
        if (failOn != null) {
            args.add("--fail-on");
            args.add(failOn);
        }
        if (out != null) {
            args.add("--out");
            args.add(out.getAbsolutePath());
        }
        return args;
    }
}
