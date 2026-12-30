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

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.attribute.FileAttribute;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/// Reads, writes, moves and walks files, over `java.io.File`. File attributes,
/// links, permissions, channels and watching are not provided.
public final class Files {
    private Files() {
    }

    public static boolean exists(Path path, LinkOption... options) {
        return path.toFile().exists() || options.length > 0 && isSymbolicLink(path);
    }

    public static boolean notExists(Path path, LinkOption... options) {
        return !exists(path, options);
    }

    public static boolean isDirectory(Path path, LinkOption... options) {
        return path.toFile().isDirectory() && !(options.length > 0 && isSymbolicLink(path));
    }

    public static boolean isRegularFile(Path path, LinkOption... options) {
        return path.toFile().isFile() && !(options.length > 0 && isSymbolicLink(path));
    }

    public static boolean isSymbolicLink(Path path) {
        return NativeFiles.isLink(path.toFile().getPath());
    }

    public static long size(Path path) throws IOException {
        return existing(path).length();
    }

    private static File existing(Path path) throws IOException {
        File file = path.toFile();
        if (!file.exists()) {
            throw new NoSuchFileException(path.toString());
        }
        return file;
    }

    /// The attributes are the JDK's signature, which compiled code names; one
    /// that is given is refused.
    private static void refuse(FileAttribute<?>... attrs) {
        if (attrs.length > 0) {
            throw new UnsupportedOperationException("'" + attrs[0].name() + "' not supported as initial attribute");
        }
    }

    public static Path createDirectory(Path dir, FileAttribute<?>... attrs) throws IOException {
        refuse(attrs);
        File file = dir.toFile();
        if (!file.mkdir()) {
            if (file.exists()) {
                throw new FileAlreadyExistsException(dir.toString());
            }
            Path parent = dir.toAbsolutePath().getParent();
            throw parent != null && notExists(parent) ? new NoSuchFileException(dir.toString())
                    : new AccessDeniedException(dir.toString());
        }
        return dir;
    }

    /// Creates the directory and every missing one above it.
    public static Path createDirectories(Path dir, FileAttribute<?>... attrs) throws IOException {
        refuse(attrs);
        if (isDirectory(dir)) {
            return dir;
        }
        Path parent = dir.toAbsolutePath().getParent();
        if (parent != null) {
            createDirectories(parent);
        }
        try {
            createDirectory(dir);
        } catch (FileAlreadyExistsException e) {
            // Another thread was first, unless it is a file.
            if (!isDirectory(dir)) {
                throw e;
            }
        }
        return dir;
    }

    public static void delete(Path path) throws IOException {
        File file = path.toFile();
        if (NativeFiles.remove(file.getPath())) {
            return;
        }
        if (notExists(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new NoSuchFileException(path.toString());
        }
        String[] names = file.isDirectory() ? file.list() : null;
        throw names != null && names.length > 0 ? new DirectoryNotEmptyException(path.toString())
                : new AccessDeniedException(path.toString());
    }

    public static boolean deleteIfExists(Path path) throws IOException {
        try {
            delete(path);
            return true;
        } catch (NoSuchFileException e) {
            return false;
        }
    }

    /// Moves a file or a directory. With `ATOMIC_MOVE` it is one rename, which
    /// replaces an existing target and never leaves a half-written one, or an
    /// [AtomicMoveNotSupportedException]. Without it, a file that cannot be
    /// renamed, to another volume, is copied and then deleted.
    public static Path move(Path source, Path target, CopyOption... options) throws IOException {
        boolean atomic = false;
        boolean replace = false;
        for (CopyOption option : options) {
            if (option == StandardCopyOption.ATOMIC_MOVE) {
                atomic = true;
            } else if (option == StandardCopyOption.REPLACE_EXISTING) {
                replace = true;
            } else if (option == null) {
                throw new NullPointerException();
            } else if (option != LinkOption.NOFOLLOW_LINKS) {
                throw new UnsupportedOperationException("Unsupported option: " + option);
            }
        }
        if (notExists(source, LinkOption.NOFOLLOW_LINKS)) {
            throw new NoSuchFileException(source.toString());
        }
        File from = source.toFile();
        File to = target.toFile();
        if (atomic) {
            if (!from.renameTo(to)) {
                throw new AtomicMoveNotSupportedException(source.toString(), target.toString(),
                        "The file system refused the rename");
            }
            return target;
        }
        // A link is moved itself, so it is not the file it leads to.
        if (sameName(source, target)
                || !isSymbolicLink(source) && !isSymbolicLink(target) && same(source, target)) {
            return target;
        }
        makeRoom(target, replace);
        if (!from.renameTo(to)) {
            if (isSymbolicLink(source)) {
                throw new FileSystemException(source.toString(), target.toString(),
                        "A link cannot be moved to another volume");
            }
            if (from.isDirectory()) {
                throw new FileSystemException(source.toString(), target.toString(),
                        "A directory cannot be moved to another volume");
            }
            transfer(source, target);
            delete(source);
        }
        return target;
    }

    /// Whether both are one name in one directory, `link` and `./link` say, which
    /// must not be deleted to make room for itself.
    private static boolean sameName(Path a, Path b) throws IOException {
        Path x = a.toAbsolutePath();
        Path y = b.toAbsolutePath();
        return x.equals(y) || x.getParent() != null && y.getParent() != null
                && x.getFileName().equals(y.getFileName()) && same(x.getParent(), y.getParent());
    }

    /// Whether both lead to one file. Two hard links of a file count as two files:
    /// nothing here tells them apart from copies, and a copy between them replaces
    /// a name and keeps the contents.
    private static boolean same(Path a, Path b) throws IOException {
        return a.equals(b) || b.toFile().exists()
                && a.toFile().getCanonicalPath().equals(b.toFile().getCanonicalPath());
    }

    private static void makeRoom(Path target, boolean replace) throws IOException {
        if (exists(target, LinkOption.NOFOLLOW_LINKS)) {
            if (!replace) {
                throw new FileAlreadyExistsException(target.toString());
            }
            delete(target);
        }
    }

    /// Copies a file, or makes the directory `target` for a directory. Nothing
    /// but the contents is copied.
    public static Path copy(Path source, Path target, CopyOption... options) throws IOException {
        boolean replace = false;
        for (CopyOption option : options) {
            if (option == StandardCopyOption.REPLACE_EXISTING) {
                replace = true;
            } else if (option == null) {
                throw new NullPointerException();
            } else {
                throw new UnsupportedOperationException("Unsupported option: " + option);
            }
        }
        File from = existing(source);
        // A link at the target is replaced itself, wherever it leads.
        boolean link = isSymbolicLink(target);
        if (link && !replace) {
            throw new FileAlreadyExistsException(target.toString());
        }
        if (sameName(source, target) || !link && same(source, target)) {
            return target;
        }
        makeRoom(target, replace);
        if (from.isDirectory()) {
            return createDirectory(target);
        }
        transfer(source, target);
        return target;
    }

    private static void transfer(Path source, Path target) throws IOException {
        InputStream in = newInputStream(source);
        try {
            OutputStream out = newOutputStream(target);
            try {
                pump(in, out);
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }

    private static void pump(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) > 0) {
            out.write(buffer, 0, n);
        }
    }

    public static InputStream newInputStream(Path path, OpenOption... options) throws IOException {
        for (OpenOption option : options) {
            if (option != StandardOpenOption.READ) {
                throw new UnsupportedOperationException("'" + option + "' not allowed");
            }
        }
        return new FileInputStream(existing(path));
    }

    /// Opens a file for writing: created, or emptied when it exists, unless the
    /// options say otherwise.
    public static OutputStream newOutputStream(Path path, OpenOption... options) throws IOException {
        boolean append = false;
        boolean truncate = options.length == 0;
        boolean create = options.length == 0;
        boolean createNew = false;
        for (OpenOption option : options) {
            if (option == StandardOpenOption.APPEND) {
                append = true;
            } else if (option == StandardOpenOption.TRUNCATE_EXISTING) {
                truncate = true;
            } else if (option == StandardOpenOption.CREATE) {
                create = true;
            } else if (option == StandardOpenOption.CREATE_NEW) {
                createNew = true;
            } else if (option != StandardOpenOption.WRITE) {
                throw new IllegalArgumentException(option + " not allowed");
            }
        }
        if (append && truncate) {
            throw new IllegalArgumentException("APPEND + TRUNCATE_EXISTING not allowed");
        }
        File file = path.toFile();
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null && notExists(parent)) {
            throw new NoSuchFileException(path.toString());
        }
        if (createNew) {
            if (!file.createNewFile()) {
                throw new FileAlreadyExistsException(path.toString());
            }
        } else if (!file.exists()) {
            if (!create) {
                throw new NoSuchFileException(path.toString());
            }
        } else if (!append && !truncate && file.length() > 0) {
            // The JDK overwrites the start of the file and keeps the rest.
            throw new UnsupportedOperationException(
                    "Writing over a file needs TRUNCATE_EXISTING or APPEND here");
        }
        return new FileOutputStream(file, append);
    }

    public static byte[] readAllBytes(Path path) throws IOException {
        InputStream in = newInputStream(path);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(path.toFile().length() + 1, 1 << 20));
            pump(in, out);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    public static String readString(Path path) throws IOException {
        return readString(path, StandardCharsets.UTF_8);
    }

    /// The contents as text. Bytes that are not text in `cs` are a
    /// `CharacterCodingException`, as is text [#writeString] cannot encode.
    public static String readString(Path path, Charset cs) throws IOException {
        byte[] bytes = readAllBytes(path);
        String text = new String(bytes, cs);
        // Decoding replaces what it cannot read, which does not encode back.
        if (!Arrays.equals(bytes, text.getBytes(cs))) {
            throw new CharacterCodingException();
        }
        return text;
    }

    public static Path write(Path path, byte[] bytes, OpenOption... options) throws IOException {
        OutputStream out = newOutputStream(path, options);
        try {
            out.write(bytes, 0, bytes.length);
        } finally {
            out.close();
        }
        return path;
    }

    public static Path writeString(Path path, CharSequence csq, OpenOption... options) throws IOException {
        return writeString(path, csq, StandardCharsets.UTF_8, options);
    }

    public static Path writeString(Path path, CharSequence csq, Charset cs, OpenOption... options)
            throws IOException {
        String text = csq.toString();
        byte[] bytes = text.getBytes(cs);
        if (!text.equals(new String(bytes, cs))) {
            throw new CharacterCodingException();
        }
        return write(path, bytes, options);
    }

    /// What is in a directory, in no particular order.
    public static Stream<Path> list(Path dir) throws IOException {
        List<Path> out = new ArrayList<Path>();
        for (String name : names(dir)) {
            out.add(dir.resolve(name));
        }
        return out.stream();
    }

    private static String[] names(Path dir) throws IOException {
        File file = existing(dir);
        if (!file.isDirectory()) {
            throw new NotDirectoryException(dir.toString());
        }
        String[] names = file.list();
        if (names == null) {
            throw new AccessDeniedException(dir.toString());
        }
        return names;
    }

    public static Stream<Path> walk(Path start, FileVisitOption... options) throws IOException {
        return walk(start, Integer.MAX_VALUE, options);
    }

    /// `start` and everything under it, a directory before what it holds. Links
    /// to directories are listed and not entered; `FOLLOW_LINKS` is refused.
    ///
    /// The tree is read by this call, where the JDK reads it as the stream is
    /// consumed: a directory that cannot be read fails here, and one that is
    /// deleted meanwhile is passed over.
    public static Stream<Path> walk(Path start, int maxDepth, FileVisitOption... options)
            throws IOException {
        if (maxDepth < 0) {
            throw new IllegalArgumentException("'maxDepth' is negative");
        }
        if (options.length > 0) {
            throw new UnsupportedOperationException("Links are not followed");
        }
        if (notExists(start, LinkOption.NOFOLLOW_LINKS)) {
            throw new NoSuchFileException(start.toString());
        }
        List<Path> out = new ArrayList<Path>();
        // A stack rather than recursion: a deep tree must not end the thread.
        List<Path> paths = new ArrayList<Path>();
        List<Integer> depths = new ArrayList<Integer>();
        paths.add(start);
        depths.add(Integer.valueOf(0));
        while (!paths.isEmpty()) {
            Path path = paths.remove(paths.size() - 1);
            int depth = depths.remove(depths.size() - 1).intValue();
            out.add(path);
            if (depth >= maxDepth || !isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            String[] names;
            try {
                names = names(path);
            } catch (AccessDeniedException e) {
                if (path.toFile().exists()) {
                    throw e;
                }
                continue;
            } catch (NoSuchFileException e) {
                continue;
            }
            for (int i = names.length - 1; i >= 0; i--) {
                paths.add(path.resolve(names[i]));
                depths.add(Integer.valueOf(depth + 1));
            }
        }
        return out.stream();
    }
}
