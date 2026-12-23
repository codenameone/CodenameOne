/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
package com.codename1.python.transpiler.api;

import java.io.InputStream;

/// Where the transpiler reads the files it carries: the Python standard
/// library and site packages it compiles with a program, its templates and
/// its tables.
///
/// In a build they are class path resources, the default. A device has no
/// directories among its resources -- they are flat -- so Codename One Instant
/// packs them into one file and installs a [Loader] over it before the first
/// transpile.
public final class TranspilerResources {
    /// Opens a resource by its absolute class path name.
    public interface Loader {
        /// The resource at `path` (`/com/codename1/python/stdlib/json.py`), or
        /// null when there is none.
        InputStream open(String path);
    }

    private static Loader loader = new Loader() {
        @Override
        public InputStream open(String path) {
            return TranspilerResources.class.getResourceAsStream(path);
        }
    };

    private TranspilerResources() {
    }

    /// Replaces where resources are read from. Set once, before the first
    /// transpile.
    public static void setLoader(Loader l) {
        loader = l;
    }

    /// The resource at the absolute name `path`, or null.
    public static InputStream open(String path) {
        return loader.open(path);
    }

    /// Whether the resource at the absolute name `path` exists.
    public static boolean exists(String path) {
        try (InputStream in = loader.open(path)) {
            return in != null;
        } catch (java.io.IOException e) {
            // it exists; failing to close a read stream changes nothing
            return true;
        }
    }
}
