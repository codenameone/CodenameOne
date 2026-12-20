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

import java.io.IOException;
import java.util.Set;

/// Where the transpiler reads the Java a program may call: the classes on the
/// build's class path, and the JDK's own record of Java 17.
///
/// The transpiler runs in two places. In a build, the class path is jars and
/// directories, read by `com.codename1.python.transpiler.jvm.JvmClassSource`.
/// On a device (Codename One Instant) there are no files and no JDK, only the
/// stub library the device compiler also compiles against, so this interface
/// names nothing a device lacks: no `java.io.File`, no zip, no file system.
public interface ClassSource {
    /// No classes at all: a program that calls no Java needs none.
    ClassSource NONE = new ClassSource() {
        @Override
        public byte[] classFile(String path) {
            return null;
        }

        @Override
        public byte[] jdkClass(String path) {
            return null;
        }

        @Override
        public Set<String> poolNames(String prefix) {
            return null;
        }

        @Override
        public void close() {
            // nothing is open
        }
    };

    /// The class file at `path` (`java/util/List.class`) on the class path,
    /// or null when there is none.
    byte[] classFile(String path) throws IOException;

    /// The class file at `path` as Java 17 declares it -- what javac
    /// `--release 17` compiles against -- or null when that is unknown here.
    /// The generated Java is compiled for Java 17, so a member only a newer
    /// JDK has must not be bridged.
    byte[] jdkClass(String path) throws IOException;

    /// Every identifier among the constant pool strings of the classes whose
    /// path starts with `prefix` (`com/codename1/python/`), or null when the
    /// class path has no class there. These are the names such classes may
    /// look up in a module or on an object, so the build keeps them.
    Set<String> poolNames(String prefix) throws IOException;

    /// Releases whatever this source opened. It may be read again after.
    void close() throws IOException;
}
