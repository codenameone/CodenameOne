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

import java.io.IOException;

/// Where the visualizer's data comes from: the code model of one tree, asked one request
/// at a time in the line protocol of `CodeModelCLI serve` (`summary`, `packages`,
/// `type com.example.Foo`, `diff`, ...), each answered by one JSON document.
///
/// The desktop launcher supplies the implementation; the app calls it from a worker
/// thread, never the EDT, and an implementation answers one request at a time.
public interface ModelService {
    /// Answers one request; a failure is an object with an `error` member.
    String ask(String request);

    /// The text of a file under the indexed root, by its path relative to the root.
    String read(String path) throws IOException;

    /// The indexed root, as an absolute path.
    String getRoot();

    /// The revision the branch is compared against, or null. Without one given at the start it is
    /// what the screens were compared with, and `ui follow SHA` takes that of a newer comparison.
    String getBase();

    /// What indexing is doing right now, for the loading screen; null once it is done or
    /// before it starts. Called on the EDT, so it must not block.
    String progress();

    /// Whether the root is a Codename One application, whose screens can be compared.
    /// `ask` then also answers `ui screens`, `ui screen NAME`, `ui verdict JSON`, `ui run`
    /// and `ui follow SHA`, whose `changed` says whether the code has another base than before.
    boolean hasScreens();

    /// The bytes of a picture a `ui` answer names.
    byte[] picture(String path) throws IOException;
}
