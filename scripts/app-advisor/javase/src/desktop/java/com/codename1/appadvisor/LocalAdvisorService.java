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

import com.codename1.impl.javase.IdeLauncher;
import com.codename1.tools.advisor.AdvisorSession;

import java.io.File;
import java.util.List;
import java.util.Map;

/// Answers the window in process.
final class LocalAdvisorService implements AdvisorService {
    private final String root;
    private final AdvisorSession session;
    private final Opener opener;

    /// Starts an editor; the tests put their own in, so that none opens on somebody's screen.
    interface Opener {
        boolean open(File file, int line);
    }

    /// @param args the arguments of the advisor's command line
    LocalAdvisorService(String root, List<String> args) {
        this(root, args, IdeLauncher::open);
    }

    LocalAdvisorService(String root, List<String> args, Opener opener) {
        this.opener = opener;
        this.root = root;
        this.session = AdvisorSession.open(args.toArray(new String[args.size()]));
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
    public String source(String where) {
        return session.source(where);
    }

    @Override
    public String open(String path, int line) {
        String at = session.locate(path, line);
        Map<String, Object> place = Data.parse(at);
        if (Data.error(place) != null) {
            return at;
        }
        String file = Data.s(place, "file");
        return opener.open(new File(file), Math.max(1, line)) ? "{}" : "{\"error\":\"No editor could be started. "
                + "Name yours with -Dcodename1.ide.command.\"}";
    }

    @Override
    public String root() {
        return root;
    }
}
