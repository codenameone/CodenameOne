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

import java.util.List;

/// Told when a cached body stops being true, so a CDN in front of the API can
/// drop it. The default only logs.
///
/// A purge names keys, never URLs: a post's body is cached under the
/// `Surrogate-Key` and `Cache-Tag` `post-<id>` (see `FeedCaching#key`) whatever
/// query string asked for it, which is what Fastly and Cloudflare purge by.
public interface CdnPurger {
    /// Keys (`FeedCaching.key(postId)`) whose cached answers are stale. Never
    /// throws: a CDN that cannot be reached costs a stale body for its
    /// lifetime, not a failed request.
    void purge(List<String> keys);
}
