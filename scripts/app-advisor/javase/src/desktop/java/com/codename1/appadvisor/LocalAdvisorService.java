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
package com.codename1.appadvisor;

import com.codename1.io.Log;
import com.codename1.tools.advisor.AdvisorSession;

import java.io.IOException;
import java.util.List;

/// Answers the window in process.
final class LocalAdvisorService implements AdvisorService {
    private final String root;
    private final AdvisorSession session;

    /// @param args the arguments of the advisor's command line
    LocalAdvisorService(String root, List<String> args) {
        this.root = root;
        this.session = AdvisorSession.open(args.toArray(new String[args.size()]));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                session.close();
            } catch (IOException e) {
                // A copy of the classes stays in the temporary directory.
                Log.e(e);
            }
        }, "app-advisor-close"));
    }

    @Override
    public String report(boolean again) {
        return again ? session.reload() : session.report();
    }

    @Override
    public String markdown() {
        return session.markdown();
    }

    @Override
    public String preview(String hint, String value) {
        return session.preview(hint, value);
    }

    @Override
    public String apply(String hint, String value) {
        return session.apply(hint, value);
    }

    @Override
    public String accept(String id, String where, String reason) {
        return session.accept(id, where, reason);
    }

    @Override
    public String edit(String path, int line, int finding) {
        return session.edit(path, line, finding);
    }

    @Override
    public String insert(int finding, String text, int offset) {
        return session.insert(finding, text, offset);
    }

    @Override
    public String check(String path, String text) {
        return session.check(path, text);
    }

    @Override
    public String save(String path, String base, String text) {
        return session.save(path, base, text);
    }

    @Override
    public String undo(String path) {
        return session.undo(path);
    }

    @Override
    public String fillIcon(String path) {
        return session.fillIcon(path);
    }

    @Override
    public String complete(String path, String text, int offset) {
        return session.complete(path, text, offset);
    }

    @Override
    public String root() {
        return root;
    }
}
