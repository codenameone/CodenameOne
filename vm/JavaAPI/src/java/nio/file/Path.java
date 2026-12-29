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
package java.nio.file;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.Iterator;

/// A path in the file system `java.io.File` reaches.
///
/// A sequence of names separated by `/`, after an optional root, which is `/`.
/// The methods that only rearrange names (`resolve`, `relativize`,
/// `normalize`, `getParent`, `startsWith`, ...) answer what the JDK answers
/// on a Unix file system.
///
/// `getFileSystem()` and `register(...)` are not provided: there is one file
/// system and it cannot be watched. [#toRealPath] is
/// `File.getCanonicalPath()`.
public interface Path extends Comparable<Path>, Iterable<Path> {

    /// The path `first`, with each of `more` appended as further names.
    static Path of(String first, String... more) {
        return PathImpl.of(first, more);
    }

    /// The path a `file:` URI names.
    static Path of(URI uri) {
        return PathImpl.of(uri);
    }

    boolean isAbsolute();

    Path getRoot();

    Path getFileName();

    Path getParent();

    int getNameCount();

    Path getName(int index);

    Path subpath(int beginIndex, int endIndex);

    boolean startsWith(Path other);

    boolean startsWith(String other);

    boolean endsWith(Path other);

    boolean endsWith(String other);

    Path normalize();

    Path resolve(Path other);

    Path resolve(String other);

    Path resolveSibling(Path other);

    Path resolveSibling(String other);

    Path relativize(Path other);

    URI toUri();

    Path toAbsolutePath();

    /// The absolute path with `.` and `..` resolved, and symbolic links where
    /// the file system can. Throws [NoSuchFileException] when nothing is there.
    Path toRealPath(LinkOption... options) throws IOException;

    File toFile();

    @Override
    Iterator<Path> iterator();

    @Override
    int compareTo(Path other);
}
