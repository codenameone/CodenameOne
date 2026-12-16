/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.plaza.media;

import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.ConditionalOnMissingBean;
import com.codename1.backend.annotations.Value;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/// Media on local disk, in the directory `plaza.media.dir` names (default
/// `data/media` under the working directory). Ids are hex digests, checked
/// before they become a file name.
@Component
@ConditionalOnMissingBean(BlobStore.class)
public class DiskBlobStore implements BlobStore {
    private final File dir;

    public DiskBlobStore(@Value("${plaza.media.dir:}") String directory) {
        this.dir = new File(directory == null || directory.length() == 0 ? "data/media"
                : directory);
    }

    private File file(String id) throws IOException {
        if (id.length() == 0 || id.length() > 128) {
            throw new IOException("Bad media id");
        }
        for (int iter = 0; iter < id.length(); iter++) {
            char c = id.charAt(iter);
            if (!(c >= '0' && c <= '9' || c >= 'a' && c <= 'f')) {
                throw new IOException("Bad media id");
            }
        }
        return new File(dir, id);
    }

    @Override
    public void put(String id, byte[] bytes) throws IOException {
        File target = file(id);
        if (target.exists()) {
            return;
        }
        if (!dir.exists() && !dir.mkdirs() && !dir.exists()) {
            throw new IOException("Cannot create " + dir);
        }
        File part = new File(dir, id + ".part");
        OutputStream out = new FileOutputStream(part);
        try {
            out.write(bytes);
        } finally {
            out.close();
        }
        if (!part.renameTo(target) && !target.exists()) {
            throw new IOException("Cannot store " + id);
        }
    }

    @Override
    public byte[] get(String id) throws IOException {
        File source = file(id);
        if (!source.exists()) {
            return null;
        }
        InputStream in = new FileInputStream(source);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n = in.read(buffer);
            while (n >= 0) {
                out.write(buffer, 0, n);
                n = in.read(buffer);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }
}
