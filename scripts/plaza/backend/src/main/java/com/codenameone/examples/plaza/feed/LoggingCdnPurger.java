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

import java.util.ArrayList;
import java.util.List;

/// The purger when no CDN is configured: says what would be purged, and keeps
/// the last keys for the tests. Chosen by `Services#cdnPurger`.
public class LoggingCdnPurger implements CdnPurger {
    private List<String> last = new ArrayList<String>();

    @Override
    public void purge(List<String> keys) {
        last = new ArrayList<String>(keys);
        System.out.println("cdn purge " + keys); // NOPMD SystemPrintln - the default has no CDN
    }

    /// The keys of the latest purge.
    public List<String> last() {
        return last;
    }
}
