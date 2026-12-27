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
package com.codenameone.examples.fieldline.field;

import com.codename1.backend.annotations.Component;
import com.codename1.backend.orm.EntityManager;
import com.codename1.backend.sync.SyncFiles;
import com.codenameone.examples.fieldline.domain.Work;

import java.io.IOException;
import java.util.Base64;

/// The pictures behind the photos and the signatures. A row holds a reference
/// to its picture; the REST contract carries the picture itself, in Base64.
@Component
public class Evidence {
    private final SyncFiles files;

    public Evidence(EntityManager entities) throws IOException {
        files = new SyncFiles(entities);
    }

    /// Not to be called in a transaction: it makes its own, one a part.
    String store(byte[] picture) throws IOException {
        return files.store(picture);
    }

    /// The picture, or null while the phone that took it has yet to send it.
    String base64(String data) throws IOException {
        if (!Work.isReference(data)) {
            return data;
        }
        byte[] picture = files.read(data);
        return picture == null ? null : Base64.getEncoder().encodeToString(picture);
    }
}
