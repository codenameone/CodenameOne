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
package com.codename1.tools.dbmodel;

import com.codename1.build.Log;
import com.codename1.maven.annotations.AnnotatedClass;
import com.codename1.maven.annotations.ClassScanner;
import com.codename1.maven.annotations.ProcessingException;
import com.codename1.maven.annotations.ProcessorContext;
import com.codename1.maven.processors.MigrationScript;
import com.codename1.maven.processors.OrmAnnotationProcessor;
import com.codename1.maven.processors.OrmMappingSnapshot;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;

/// Reads a project the way its build does: the compiled classes through the
/// ORM processor's analysis pass, and the migration scripts through the build's
/// own scanner. Nothing is written into the project.
final class ProjectReader {
    /// The mapping, or null when the classes could not be read.
    OrmMappingSnapshot mapping;
    /// What the build would refuse, verbatim.
    final List<String> buildErrors = new ArrayList<String>();
    final List<MigrationScript> migrations = new ArrayList<MigrationScript>();
    boolean serverSide;

    /// `flavour` is "client", "server" or null to read it from the classpath
    /// as the build does.
    static ProjectReader read(File classes, List<String> classpath, File projectDir, String flavour)
            throws IOException {
        ProjectReader r = new ProjectReader();
        Map<String, AnnotatedClass> index;
        try {
            index = classes != null && classes.isDirectory() ? ClassScanner.scan(classes)
                    : new HashMap<String, AnnotatedClass>();
        } catch (ProcessingException e) {
            throw new IOException("Could not read " + classes + ": " + e.getMessage(), e);
        }
        r.serverSide = flavour == null ? onClasspath(classpath, "com/codename1/backend/Database.class")
                && !onClasspath(classpath, "com/codename1/db/Database.class") : "server".equals(flavour);
        File out = classes != null ? classes : Files.createTempDirectory("cn1-db-model").toFile();
        ProcessorContext ctx = new ProcessorContext(out, null, index, new QuietLog(), projectDir, null, null,
                Collections.<String>emptyList(), "UTF-8", classpath);
        try {
            r.mapping = new OrmAnnotationProcessor().analyze(ctx, r.serverSide);
        } catch (ProcessingException e) {
            r.buildErrors.add(e.getMessage());
        }
        r.migrations.addAll(MigrationScript.scan(ctx, r.serverSide));
        for (ProcessorContext.ProcessingError error : ctx.getErrors()) {
            r.buildErrors.add(error.getMessage());
        }
        Collections.sort(r.buildErrors);
        return r;
    }

    private static boolean onClasspath(List<String> classpath, String entry) {
        for (String element : classpath) {
            File f = new File(element);
            if (f.isDirectory() && new File(f, entry).isFile()) {
                return true;
            }
            if (f.isFile()) {
                try (ZipFile zip = new ZipFile(f)) {
                    if (zip.getEntry(entry) != null) {
                        return true;
                    }
                } catch (IOException notAnArchive) {
                    continue;
                }
            }
        }
        return false;
    }

    /// The indexes every migration script declares, whatever engine it is for.
    MigrationIndexes migrationIndexes() {
        MigrationIndexes out = new MigrationIndexes();
        for (MigrationScript script : migrations) {
            out.read(script.getText());
        }
        return out;
    }

    /// Applies the scripts for SQLite (the common ones and the `sqlite`
    /// directory's) to an in-memory database and reads the schema they leave.
    /// A script SQLite cannot run is reported, and the schema up to it kept.
    Schema migrationSchema(List<String> problems) {
        if (migrations.isEmpty()) {
            return null;
        }
        // Only scripts SQLite can run build this schema. A project whose scripts are
        // all for another engine (a server on MySQL) would otherwise be compared with an
        // empty schema and every table reported missing; it has nothing to compare here,
        // and --url compares it with its real database instead.
        boolean any = false;
        for (MigrationScript script : migrations) {
            any |= script.getVendor() == null || "sqlite".equals(script.getVendor());
        }
        if (!any) {
            return null;
        }
        try (Connection c = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            for (MigrationScript script : migrations) {
                if (script.getVendor() != null && !"sqlite".equals(script.getVendor())) {
                    continue;
                }
                try (Statement st = c.createStatement()) {
                    for (String sql : Engine.SQLITE.dialect.splitStatements(script.getText())) {
                        if (sql.trim().length() > 0) {
                            st.execute(sql);
                        }
                    }
                } catch (SQLException | IOException e) {
                    problems.add(script.getName() + ": " + e.getMessage());
                    break;
                }
            }
            Schema s = SchemaReader.read(c, Engine.SQLITE);
            return copyAs(s, "migrations");
        } catch (SQLException e) {
            problems.add("SQLite: " + e.getMessage());
            return null;
        }
    }

    private static Schema copyAs(Schema s, String source) {
        Schema out = new Schema(source, s.engine);
        for (Schema.Table t : s.tables()) {
            if (!"flyway_schema_history".equals(Schema.fold(t.name))) {
                out.add(t);
            }
        }
        return out;
    }

    /// Swallows the processor's log: the CLI's standard output is JSON.
    static final class QuietLog implements Log {
        @Override
        public boolean isDebugEnabled() {
            return false;
        }

        @Override
        public void debug(CharSequence content) {
        }

        @Override
        public void debug(CharSequence content, Throwable error) {
        }

        @Override
        public void debug(Throwable error) {
        }

        @Override
        public boolean isInfoEnabled() {
            return false;
        }

        @Override
        public void info(CharSequence content) {
        }

        @Override
        public void info(CharSequence content, Throwable error) {
        }

        @Override
        public void info(Throwable error) {
        }

        @Override
        public boolean isWarnEnabled() {
            return false;
        }

        @Override
        public void warn(CharSequence content) {
        }

        @Override
        public void warn(CharSequence content, Throwable error) {
        }

        @Override
        public void warn(Throwable error) {
        }

        @Override
        public boolean isErrorEnabled() {
            return false;
        }

        @Override
        public void error(CharSequence content) {
        }

        @Override
        public void error(CharSequence content, Throwable error) {
        }

        @Override
        public void error(Throwable error) {
        }
    }
}
