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

import com.codename1.appkit.server.Caller;
import com.codename1.backend.ResponseStatusException;
import com.codenameone.examples.plaza.Roles;

/// Who is asking, for the paths that are open to people who have not signed in.
public final class Viewer {
    private Viewer() {
    }

    /// The signed-in name, or empty for a visitor.
    public static String name() {
        try {
            String name = Caller.name();
            return "anonymousUser".equals(name) ? "" : name;
        } catch (ResponseStatusException notSignedIn) {
            return "";
        }
    }

    /// Whether the caller moderates or administers.
    public static boolean staff() {
        return Caller.hasRole(Roles.MODERATOR) || Caller.hasRole(Roles.ADMIN);
    }
}
