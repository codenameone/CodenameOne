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
package com.codename1.dbstudio;

import com.codename1.tools.dbmodel.DbModelSession;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/// Answers the studio's requests in process, from a `DbModelSession`.
///
/// The project is analysed on the first request, which arrives on a worker thread, so
/// the window is up while it runs. The session is not thread safe and the UI and the
/// MCP tools ask from different threads, so every request is serialised here.
final class LocalModelService implements ModelService {
    private final String root;
    private final DbModelSession session;
    private final AtomicReference<String> phase = new AtomicReference<String>();

    /// @param args the analyzer's options (`--classes`, `--url`, ...), as the CLI takes them
    LocalModelService(String root, List<String> args) throws IOException {
        this.root = new File(root).getCanonicalPath();
        this.session = DbModelSession.open(args.toArray(new String[args.size()]));
        phase.set("Analysing " + this.root);
    }

    /// Model requests are serialised; a SQL statement is not, so a slow query (bounded by
    /// the analyzer's timeout) never holds up the views or the other tools.
    @Override
    public String ask(String request) {
        if (DbModelSession.isStatement(request)) {
            return session.ask(request);
        }
        synchronized (this) {
            try {
                return session.ask(request);
            } finally {
                phase.set(null);
            }
        }
    }

    @Override
    public String getRoot() {
        return root;
    }

    @Override
    public boolean hasDatabase() {
        return session.hasDatabase();
    }

    @Override
    public String progress() {
        return phase.get();
    }
}
