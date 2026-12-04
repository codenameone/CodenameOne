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
package com.codenameone.office.server.storage;

import com.codename1.backend.storage.ObjectInfo;
import com.codename1.backend.storage.ObjectStorage;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// An [ObjectStorage] in a directory of the server's own disk: one directory
/// per bucket, a slash in a key a subdirectory. It is what a self-hosted server
/// uses when no cloud store is configured. A write goes to a temporary file
/// renamed into place, so a reader never sees half an object.
///
/// It cannot presign: there is no URL a device could reach the disk by.
public class FileObjectStorage implements ObjectStorage {
    private static final String PARTIAL = ".partial";
    private final File root;

    public FileObjectStorage(File root) {
        this.root = root;
    }

    @Override
    public String getName() {
        return "file";
    }

    @Override
    public void createBucket(String bucket) throws IOException {
        File dir = bucket(bucket);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Cannot create the storage directory " + dir);
        }
    }

    @Override
    public String putObject(String bucket, String key, byte[] content, String contentType)
            throws IOException {
        File target = file(bucket, key);
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create " + parent);
        }
        File temp = new File(target.getPath() + PARTIAL);
        byte[] bytes = content == null ? new byte[0] : content;
        try (OutputStream out = new FileOutputStream(temp)) {
            out.write(bytes);
        }
        if (target.exists() && !target.delete() || !temp.renameTo(target)) {
            throw new IOException("Cannot store " + key);
        }
        return Integer.toHexString(bytes.length);
    }

    @Override
    public byte[] getObject(String bucket, String key) throws IOException {
        File f = file(bucket, key);
        if (!f.isFile()) {
            throw new FileNotFoundException("No object " + key + " in " + bucket);
        }
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n = in.read(buffer);
            while (n >= 0) {
                out.write(buffer, 0, n);
                n = in.read(buffer);
            }
            return out.toByteArray();
        }
    }

    @Override
    public ObjectInfo headObject(String bucket, String key) throws IOException {
        File f = file(bucket, key);
        if (!f.isFile()) {
            return null;
        }
        return new ObjectInfo(key, f.length(), "application/octet-stream",
                Long.toHexString(f.length()), "");
    }

    @Override
    public void deleteObject(String bucket, String key) throws IOException {
        File f = file(bucket, key);
        if (f.exists() && !f.delete()) {
            throw new IOException("Cannot delete " + key);
        }
    }

    @Override
    public List<String> listObjects(String bucket, String prefix, int max) throws IOException {
        List<String> out = new ArrayList<>();
        walk(bucket(bucket), "", prefix == null ? "" : prefix, out);
        Collections.sort(out);
        return out.size() > max && max > 0 ? new ArrayList<>(out.subList(0, max)) : out;
    }

    @Override
    public String presignGet(String bucket, String key, int seconds) throws IOException {
        throw new IOException("Objects on the server's disk have no presigned URL");
    }

    @Override
    public String presignPut(String bucket, String key, int seconds) throws IOException {
        throw new IOException("Objects on the server's disk have no presigned URL");
    }

    private static void walk(File dir, String path, String prefix, List<String> out) {
        String[] names = dir.list();
        if (names == null) {
            return;
        }
        for (String name : names) {
            if (name.endsWith(PARTIAL)) {
                continue;
            }
            File f = new File(dir, name);
            String key = path + name;
            if (f.isFile()) {
                if (key.startsWith(prefix)) {
                    out.add(key);
                }
            } else {
                walk(f, key + "/", prefix, out);
            }
        }
    }

    private File bucket(String bucket) throws IOException {
        checkSegment(bucket, bucket);
        return new File(root, bucket);
    }

    /// The file of `key`; a key that would climb out of its bucket (an empty,
    /// `.` or `..` segment, a backslash, a NUL) is refused.
    File file(String bucket, String key) throws IOException {
        if (key == null || key.length() == 0) {
            throw new IOException("An object needs a key");
        }
        File f = bucket(bucket);
        int from = 0;
        while (from <= key.length()) {
            int slash = key.indexOf('/', from);
            int end = slash < 0 ? key.length() : slash;
            String segment = key.substring(from, end);
            checkSegment(segment, key);
            f = new File(f, segment);
            from = end + 1;
        }
        return f;
    }

    private static void checkSegment(String segment, String whole) throws IOException {
        if (segment == null || segment.length() == 0 || ".".equals(segment) || "..".equals(segment)
                || segment.indexOf('\\') >= 0 || segment.indexOf('\0') >= 0
                || segment.endsWith(PARTIAL)) {
            throw new IOException("Not a valid storage name: " + whole);
        }
    }
}
