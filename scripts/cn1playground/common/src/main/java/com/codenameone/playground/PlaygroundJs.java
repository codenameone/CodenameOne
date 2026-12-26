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

/**
 * The JavaScript build's half of loading compiled code: classes translated by the
 * in-browser translator are evaluated in the VM worker's global scope, after which
 * they are ordinary classes ({@code Class.forName} finds them).
 */
final class PlaygroundJs {
    private PlaygroundJs() {
    }

    /**
     * Evaluates translated classes. {@code classNames} (comma separated, as the VM names
     * them) lets the loader refuse a class that would replace one of the Playground's own.
     */
    @org.teavm.jso.JSBody(params = {"source", "classNames"}, script = "__cn1LoadClasses(source, classNames);")
    static native void loadClasses(String source, String classNames);

    /**
     * Fetches a script of this bundle and evaluates it in the VM worker, without blocking
     * the UI; {@link #chunkState} says how far it got. The worker's own query is the bundle
     * version, so the script is cached exactly as long as the rest of the bundle.
     */
    @org.teavm.jso.JSBody(params = {"name"}, script = "var s = self.__cn1PlaygroundChunk = {state: 1, error: ''};"
            + "fetch(new URL(name, self.location.href).href + self.location.search).then(function(r) {"
            + "if (!r.ok) { throw new Error('HTTP ' + r.status); } return r.text(); }).then(function(source) {"
            + "__cn1LoadClasses(source, ''); s.state = 2; })"
            + "['catch'](function(e) { s.error = String(e && e.message || e); s.state = 3; });")
    static native void startChunk(String name);

    /** 1 while {@link #startChunk} is under way, 2 when the script ran, 3 when it failed. */
    @org.teavm.jso.JSBody(script = "return self.__cn1PlaygroundChunk ? self.__cn1PlaygroundChunk.state : 0;")
    static native int chunkState();

    @org.teavm.jso.JSBody(script = "return self.__cn1PlaygroundChunk ? self.__cn1PlaygroundChunk.error : '';")
    static native String chunkError();
}
