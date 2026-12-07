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
package com.codenameone.examples.plaza.feed;

import com.codename1.backend.HttpServer;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.PathVariable;
import com.codename1.backend.annotations.RestController;
import com.codename1.backend.annotations.Transactional;
import com.codenameone.examples.plaza.domain.Media;
import com.codenameone.examples.plaza.media.BlobStore;
import com.codenameone.examples.plaza.repository.MediaRepository;

import java.io.IOException;

/// The bytes of an upload, at `/api/media/{id}`. The id is the digest of the
/// bytes, so what it answers never changes and is cached for good.
@RestController
public class MediaFiles {
    private final MediaRepository media;
    private final BlobStore blobs;

    public MediaFiles(MediaRepository media, BlobStore blobs) {
        this.media = media;
        this.blobs = blobs;
    }

    @GetMapping("/api/media/{id}")
    @Transactional(readOnly = true)
    public HttpServer.Response file(@PathVariable("id") String id) throws IOException {
        Media row = media.findById(id);
        byte[] bytes = row == null ? null : blobs.get(id);
        if (bytes == null) {
            throw new ResponseStatusException(404, "No such media");
        }
        return new HttpServer.Response(200, row.getContentType(), bytes)
                .header("Cache-Control", "public, max-age=31536000, immutable")
                .header("X-Content-Type-Options", "nosniff");
    }
}
