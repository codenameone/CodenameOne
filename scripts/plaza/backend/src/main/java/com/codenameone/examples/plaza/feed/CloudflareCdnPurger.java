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

import com.codename1.backend.Web;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// Purges by `Cache-Tag` through Cloudflare's API: a JSON POST of
/// `{"tags":[...]}` to `/zones/<zone>/purge_cache` with a bearer token.
/// Settings: `plaza.cdn.cloudflare.zone` and `plaza.cdn.cloudflare.token`.
///
/// A failure is logged and swallowed: the caller is a request that already
/// changed the post, and the stale body ages out by itself.
public class CloudflareCdnPurger implements CdnPurger {
    /// Cloudflare accepts at most this many tags in one call.
    static final int MAX_TAGS = 30;

    private final String zone;
    private final String token;

    public CloudflareCdnPurger(String zone, String token) {
        this.zone = zone;
        this.token = token;
    }

    @Override
    public void purge(List<String> keys) {
        for (int from = 0; from < keys.size(); from += MAX_TAGS) {
            List<String> batch = keys.subList(from, Math.min(keys.size(), from + MAX_TAGS));
            try {
                List headers = new ArrayList();
                headers.add("Authorization: Bearer " + token);
                headers.add("Content-Type: application/json");
                Web.Result sent = Web.request("POST",
                        "https://api.cloudflare.com/client/v4/zones/" + zone + "/purge_cache",
                        headers, body(batch).getBytes("UTF-8"));
                if (!sent.isSuccess()) {
                    System.err.println("cdn purge: Cloudflare answered " + sent.getStatus()); // NOPMD SystemPrintln - no logger in a sample
                }
            } catch (IOException | RuntimeException failed) {
                System.err.println("cdn purge failed: " + failed); // NOPMD SystemPrintln - no logger in a sample
            }
        }
    }

    /// The request body. Keys are `post-` and hex, so nothing needs escaping.
    static String body(List<String> keys) {
        StringBuilder out = new StringBuilder("{\"tags\":[");
        for (int iter = 0; iter < keys.size(); iter++) {
            if (iter > 0) {
                out.append(',');
            }
            out.append('"').append(keys.get(iter)).append('"');
        }
        return out.append("]}").toString();
    }
}
