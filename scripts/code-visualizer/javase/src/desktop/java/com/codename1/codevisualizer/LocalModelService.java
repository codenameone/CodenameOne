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
package com.codename1.codevisualizer;

import com.codename1.tools.codemodel.CodeModelSession;
import com.codename1.tools.uimodel.UiModelSession;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;

/// Answers the visualizer's requests in process, from a `CodeModelSession`.
///
/// The tree is indexed on the first request, which arrives on a worker thread, so the
/// window is up and saying so while a large tree is parsed. The session is not thread
/// safe and the UI and the MCP tools ask from different threads, so every request is
/// serialised here.
final class LocalModelService implements ModelService {
    private final String root;
    /// The base asked for at the start, or null.
    private final String given;
    /// What the code is compared with. Without a base of its own that is what the screens were
    /// compared with: a window is about one change, and all of its views show it.
    private final AtomicReference<String> base = new AtomicReference<String>();
    private CodeModelSession session;
    /// Calls followed out from a change when tracing its impact (the CLI default).
    private static final int IMPACT_DEPTH = 4;
    private String openFailure;
    private final AtomicReference<String> phase = new AtomicReference<String>();

    /// Apart from `session`: comparing the screens takes minutes, and the code views go on
    /// answering meanwhile.
    private final UiModelSession screens;

    LocalModelService(String root, String base) throws IOException {
        this.root = new File(root).getCanonicalPath();
        given = base == null || base.trim().length() == 0 ? null : base.trim();
        screens = new UiModelSession(new File(this.root), given);
        this.base.set(given == null ? screens.comparedWith() : given);
    }

    @Override
    public String ask(String request) {
        if (request.startsWith("ui follow ")) {
            return "{\"changed\":" + follow(request.substring(10).trim()) + "}";
        }
        return request.startsWith("ui ") ? screens.ask(request.substring(3)) : askModel(request);
    }

    /// Takes the base of the comparison on show, which was made since; the next question indexes again. It is
    /// told which: another run can have put a newer one in its place by now, or be about to.
    private boolean follow(String sha) {
        String now = given == null ? screens.base(sha) : null;
        if (now == null || now.equals(base.get())) {
            return false;
        }
        synchronized (this) {
            base.set(now);
            session = null;
            openFailure = null;
        }
        return true;
    }

    private synchronized String askModel(String request) {
        if (session == null && openFailure == null) {
            try {
                session = CodeModelSession.open(root, base.get(), IMPACT_DEPTH, true, new ArrayList<String>(),
                        (what, done, total) -> phase.set(total > 0 ? what + " (" + done + " of " + total + ")" : what));
                phase.set(null);
            } catch (IOException | RuntimeException e) {
                openFailure = "Cannot index " + root + ": " + e;
            }
        }
        if (session == null) {
            return "{\"error\":" + quote(openFailure) + "}";
        }
        return session.ask(request);
    }

    @Override
    public boolean hasScreens() {
        return UiModelSession.isApplication(new File(root));
    }

    @Override
    public byte[] picture(String path) throws IOException {
        File f = new File(path).getCanonicalFile();
        // The report is a file in the build directory: it does not get to name any other.
        if (!f.getPath().startsWith(UiModelSession.outputDir(new File(root)).getCanonicalPath() + File.separator)) {
            throw new IOException("not a picture of a comparison: " + path);
        }
        return Files.readAllBytes(f.toPath());
    }

    @Override
    public String read(String path) throws IOException {
        File f = new File(root, path).getCanonicalFile();
        // A path from the model is relative to the root; anything that resolves outside it
        // (an MCP caller's "../..") is refused rather than read.
        String inside = root.endsWith(File.separator) ? root : root + File.separator;
        if (!f.getPath().startsWith(inside)) {
            throw new IOException("outside the indexed root: " + path);
        }
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    @Override
    public String getRoot() {
        return root;
    }

    @Override
    public String progress() {
        String comparing = screens.progress();
        return comparing == null ? phase.get() : comparing;
    }

    @Override
    public String getBase() {
        return base.get();
    }

    private static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                b.append('\\').append(c);
            } else if (c < 0x20) {
                b.append(' ');
            } else {
                b.append(c);
            }
        }
        return b.append('"').toString();
    }
}
