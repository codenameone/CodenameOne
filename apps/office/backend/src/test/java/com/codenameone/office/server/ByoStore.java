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
package com.codenameone.office.server;

import com.codename1.backend.storage.MemoryObjectStorage;
import com.codename1.backend.storage.ObjectInfo;
import com.codename1.backend.storage.ObjectStorage;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// A bucket of an account's own for tests: memory behind it, and any operation
/// made to fail with a provider's error on demand.
final class ByoStore implements ObjectStorage {
    final MemoryObjectStorage memory = new MemoryObjectStorage();
    final Map<String, IOException> failing = new HashMap<String, IOException>();
    boolean corrupt;

    private void maybeFail(String op) throws IOException {
        IOException e = failing.get(op);
        if (e != null) {
            throw e;
        }
    }

    @Override
    public String getName() {
        return "byo";
    }

    @Override
    public void createBucket(String bucket) throws IOException {
        maybeFail("createBucket");
        memory.createBucket(bucket);
    }

    @Override
    public String putObject(String bucket, String key, byte[] content, String contentType) throws IOException {
        maybeFail("put");
        return memory.putObject(bucket, key, content, contentType);
    }

    @Override
    public byte[] getObject(String bucket, String key) throws IOException {
        maybeFail("get");
        byte[] b = memory.getObject(bucket, key);
        return corrupt ? new byte[] {1, 2, 3} : b;
    }

    @Override
    public ObjectInfo headObject(String bucket, String key) throws IOException {
        return memory.headObject(bucket, key);
    }

    @Override
    public void deleteObject(String bucket, String key) throws IOException {
        maybeFail("delete");
        memory.deleteObject(bucket, key);
    }

    @Override
    public List<String> listObjects(String bucket, String prefix, int max) throws IOException {
        maybeFail("list");
        return memory.listObjects(bucket, prefix, max);
    }

    @Override
    public String presignGet(String bucket, String key, int seconds) throws IOException {
        throw new IOException("not here");
    }

    @Override
    public String presignPut(String bucket, String key, int seconds) throws IOException {
        throw new IOException("not here");
    }
}
