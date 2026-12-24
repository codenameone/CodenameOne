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
package com.codenameone.playground;

import java.util.Map;

/**
 * The Python to Java transpiler, as the Playground sees it. The implementation,
 * the transpiler and the Python runtime are not part of the application: they are
 * loaded the first time a Python program runs ({@link PlaygroundPython}), so a
 * visitor who writes Java never downloads them. This interface is what the two
 * sides share.
 */
public interface PlaygroundPythonToolchain {
    /** The class every Python run starts in; a {@link PlaygroundEntry}. */
    String ENTRY_CLASS = "com.codename1.generated.python.PlaygroundPythonEntry";

    /** Class files by internal name ({@code java/util/List}); null when there is none. */
    interface Classes {
        byte[] classBytes(String internalName);
    }

    /**
     * Gives the transpiler the data it reads (the bundled standard library, tables),
     * a gzipped pack written by {@code tools/BuildPythonToolchain.java}.
     */
    void initialize(byte[] pack) throws Exception;

    /**
     * Transpiles one module. Answers path to Java source, the entry class included.
     *
     * @throws PlaygroundPythonError for source that is not valid Python
     */
    Map<String, String> transpile(String source, Classes api) throws Exception;

    /** Forgets the previous program's modules; {@code print} goes to {@code out} from now on. */
    void beginRun(PlaygroundContext.Logger out);

    /** The program returned or raised: logs a last line it printed without ending it. */
    void endRun();

    /**
     * What to tell the user about something a Python program raised: the exception
     * as Python prints it, or null when {@code t} is not a Python exception.
     */
    String describe(Throwable t);
}
