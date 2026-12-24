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

import com.codename1.backend.Config;
import com.codename1.backend.storage.ObjectStorage;
import com.codename1.backend.storage.ObjectStorages;

import java.io.File;
import java.io.IOException;
import java.util.List;

/// Where the organization's blobs live, and the data-residency label that
/// goes with it.
///
/// | setting | meaning |
/// |---|---|
/// | `office.storage.url` | `file:` (default), or any `cn1.storage.url` form: `s3://<region>` (with `cn1.storage.s3.endpoint` for MinIO), `r2://<account>`, `azblob://<account>` |
/// | `office.storage.dir` | the directory of `file:` storage (default `data/blobs`) |
/// | `office.storage.bucket` | the bucket or container (default `office`) |
/// | `office.storage.residency` | a label the clients show, such as `eu` |
///
/// Credentials are never in these settings: the cloud providers read them from
/// the environment (`AWS_ACCESS_KEY_ID`, `AZURE_STORAGE_KEY`, ...) or the
/// secret files their factories document, and they sign every request by hand
/// (SigV4, SharedKey) without a vendor SDK.
public final class OfficeStorage {
    private final String url;
    private final String bucket;
    private final String residency;
    private final ObjectStorage storage;

    private OfficeStorage(String url, String bucket, String residency, ObjectStorage storage) {
        this.url = url;
        this.bucket = bucket;
        this.residency = residency;
        this.storage = storage;
    }

    /// Opens the storage `config` names; the cloud provider must be one the
    /// build compiled in (see [ObjectStorages]).
    public static OfficeStorage open(Config config) throws IOException {
        String url = setting(config, "office.storage.url", "file:");
        String bucket = setting(config, "office.storage.bucket", "office");
        String residency = setting(config, "office.storage.residency", "");
        ObjectStorage store;
        if (url.startsWith("file:")) {
            store = new FileObjectStorage(new File(setting(config, "office.storage.dir", "data/blobs")));
        } else {
            store = ObjectStorages.open(url, config);
        }
        store.createBucket(bucket);
        return new OfficeStorage(url, bucket, residency, store);
    }

    /// Storage over `store`, in `bucket`, which must exist: how a test puts an
    /// instrumented [ObjectStorage] under the server.
    public static OfficeStorage over(ObjectStorage store, String bucket) {
        return new OfficeStorage("test:", bucket, "", store);
    }

    private static String setting(Config config, String key, String def) throws IOException {
        String v = ObjectStorages.setting(config, key, null);
        return v == null ? def : v;
    }

    /// The URL the storage was opened from, which names its provider.
    public String getUrl() {
        return url;
    }

    /// The data-residency label, or "".
    public String getResidency() {
        return residency;
    }

    /// Stores `content` under `key` in the organization's bucket.
    public void put(String key, byte[] content) throws IOException {
        storage.putObject(bucket, key, content, "application/octet-stream");
    }

    /// Whether there is an object under `key`.
    public boolean exists(String key) throws IOException {
        return storage.headObject(bucket, key) != null;
    }

    /// The bytes under `key`; an IOException when there are none.
    public byte[] get(String key) throws IOException {
        return storage.getObject(bucket, key);
    }

    /// Every key under `prefix`, following the provider's pages to the end.
    public List<String> list(String prefix) throws IOException {
        return storage.listObjects(bucket, prefix, Integer.MAX_VALUE);
    }

    /// Removes `key`; removing what is not there is not an error.
    public void delete(String key) throws IOException {
        storage.deleteObject(bucket, key);
    }
}
