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
package com.codenameone.examples.lingo.web;

import com.codename1.backend.HttpServer;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.PathVariable;
import com.codename1.backend.annotations.RestController;
import com.codename1.backend.annotations.Transactional;
import com.codenameone.examples.lingo.domain.Upload;
import com.codenameone.examples.lingo.repository.UploadRepository;

/// Recorded lessons, played straight from their address.
///
/// Open to anyone who has the address, as a lesson's video must be: a media
/// player sends no bearer token. The address is a random 128-bit id, so it
/// is as hard to guess as a token; and it answers byte ranges, which a
/// player asks for to seek.
@RestController
public class MediaFiles {
    private final UploadRepository uploads;

    public MediaFiles(UploadRepository uploads) {
        this.uploads = uploads;
    }

    @GetMapping("/media/{id}")
    @Transactional(readOnly = true)
    public HttpServer.Response media(@PathVariable("id") String id, HttpServer.Request request) {
        Upload upload = id == null || id.length() > 64 ? null : uploads.findById(id);
        if (upload == null) {
            throw new ResponseStatusException(404, "No such recording");
        }
        String tag = "\"" + id + "\"";
        if (tag.equals(request.getHeader("If-None-Match"))) {
            return new HttpServer.Response(304, upload.getMime(), new byte[0]).header("ETag", tag);
        }
        byte[] data = upload.getData();
        long[] range = range(request.getHeader("Range"), data.length);
        HttpServer.Response response;
        if (range == null) {
            response = new HttpServer.Response(200, upload.getMime(), data);
        } else if (range.length == 0) {
            return new HttpServer.Response(416, "text/plain", new byte[0])
                    .header("Content-Range", "bytes */" + data.length);
        } else {
            int from = (int) range[0];
            int to = (int) range[1];
            byte[] part = new byte[to - from + 1];
            System.arraycopy(data, from, part, 0, part.length);
            response = new HttpServer.Response(206, upload.getMime(), part)
                    .header("Content-Range", "bytes " + from + "-" + to + "/" + data.length);
        }
        return response.header("ETag", tag).header("Accept-Ranges", "bytes")
                .header("Cache-Control", "public, max-age=31536000, immutable")
                .header("X-Content-Type-Options", "nosniff");
    }

    /// The one range of `bytes=a-b`, `bytes=a-` or `bytes=-n`: null for none
    /// (or one this does not serve, such as several), and an empty array for
    /// one past the end.
    static long[] range(String header, int length) {
        if (header == null || !header.startsWith("bytes=") || header.indexOf(',') >= 0) {
            return null;
        }
        String spec = header.substring(6).trim();
        int dash = spec.indexOf('-');
        if (dash < 0) {
            return null;
        }
        try {
            long from;
            long to;
            if (dash == 0) {
                long tail = Long.parseLong(spec.substring(1));
                from = Math.max(0, length - tail);
                to = length - 1;
            } else {
                from = Long.parseLong(spec.substring(0, dash));
                to = dash == spec.length() - 1 ? length - 1
                        : Math.min(length - 1, Long.parseLong(spec.substring(dash + 1)));
            }
            if (from >= length || from > to) {
                return new long[0];
            }
            return new long[] {from, to};
        } catch (NumberFormatException malformed) {
            return null;
        }
    }
}
