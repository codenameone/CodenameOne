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

import java.io.IOException;
import java.sql.SQLException;

/// The `serve` protocol in process: one request in, one JSON document out. The
/// database studio's desktop side holds one of these. Not thread safe; the
/// caller serialises requests.
public final class DbModelSession {
    private final DbModelCLI.Options options;
    private DbModel model;

    private DbModelSession(DbModelCLI.Options options) {
        this.options = options;
    }

    /// Opens a session with the CLI's options (`--classes`, `--url`, ...).
    /// The project is analysed on the first request.
    public static DbModelSession open(String... args) {
        return new DbModelSession(DbModelCLI.parse(args));
    }

    /// Whether a database is connected, so `query` and `explain` can answer.
    public boolean hasDatabase() {
        return options.url != null;
    }

    /// Whether a request runs SQL (`query` or `explain`) rather than reading the model.
    /// Those are safe to answer while another thread analyses: each opens its own
    /// read-only connection, with a timeout, and touches nothing the session holds.
    public static boolean isStatement(String request) {
        String line = request.trim();
        return line.startsWith("query ") || line.startsWith("explain ");
    }

    public String ask(String request) {
        try {
            String line = request.trim();
            if (isStatement(line)) {
                // A console statement needs no model; it opens its own connection.
                return DbModelCLI.answer(null, options, line);
            }
            if (model == null || "reload".equals(line)) {
                model = DbModelCLI.analyze(options);
                if ("reload".equals(line)) {
                    return model.summaryJson();
                }
            }
            return DbModelCLI.answer(model, options, line);
        } catch (IOException | SQLException | RuntimeException e) {
            StringBuilder sb = new StringBuilder();
            new Json.Writer(sb).beginObject().name("error").value(String.valueOf(e.getMessage())).endObject();
            return sb.toString();
        }
    }
}
