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
package com.codenameone.office;

import java.io.ByteArrayOutputStream;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;

/// Files the platform asks the app to open: a document double-clicked in Finder, or
/// `open -a` on the command line.
///
/// The ports hand them over twice. A file opened while the app runs reaches the
/// application's `URLCallback` and then the `AppArg` property, both with the same
/// `file://` URL; a file that launched the app is in `AppArg` when `runApp` starts and
/// may still be replayed through the callback afterwards. Each URL is therefore opened
/// once, and opens that arrive before the file list is up wait for it, so the list
/// does not cover the editor they opened.
final class ExternalOpens {
    /// Opens a decoded path; answers null when opened, else why not.
    interface Opener {
        String open(String path);
    }

    private final Opener opener;
    private final List<String> pending = new ArrayList<String>();
    private boolean ready;
    // the launch argument runApp opened, which the callback may deliver once more
    private String launchUrl;

    ExternalOpens(Opener opener) {
        this.opener = opener;
    }

    /// The launch argument, read once when the app starts.
    void launch(String appArg) {
        String path = toPath(appArg);
        if (path != null) {
            launchUrl = appArg;
            pending.add(path);
        }
    }

    /// A URL from the platform's callback. True when it is a file this app opens.
    boolean deliver(String url) {
        String path = toPath(url);
        if (path == null) {
            return false;
        }
        if (url.equals(launchUrl)) {
            // the cold launch's replay of what launch() already queued
            launchUrl = null;
            return true;
        }
        if (ready) {
            report(opener.open(path));
        } else {
            pending.add(path);
        }
        return true;
    }

    /// The file list is showing: opens what arrived before it.
    void ready() {
        ready = true;
        while (!pending.isEmpty()) {
            report(opener.open(pending.remove(0)));
        }
    }

    private static void report(String problem) {
        if (problem != null) {
            com.codename1.io.Log.p("Cannot open: " + problem);
            Journey.note("open-problem", problem);
        }
    }

    /// The file path a `file:` URL names, in the `file:///` form the file system
    /// reads, percent escapes decoded as UTF-8. A `+` stays a plus: it is a legal
    /// character in a file name, not a space. Null for anything but a file URL.
    static String toPath(String url) {
        if (url == null || !url.regionMatches(true, 0, "file:", 0, 5)) {
            return null;
        }
        String rest = url.substring(5);
        if (rest.regionMatches(true, 0, "//localhost/", 0, 12)) {
            rest = rest.substring(11);
        } else if (rest.startsWith("//")) {
            rest = rest.substring(2);
        }
        int start = 0;
        while (start < rest.length() - 1 && rest.charAt(start) == '/' && rest.charAt(start + 1) == '/') {
            start++;
        }
        rest = rest.substring(start);
        if (!rest.startsWith("/")) {
            return null;
        }
        // macOS hands over a document package (a Keynote, Pages or Numbers file is a folder)
        // as a directory URL ending in a slash; kept, the name had no extension after its
        // last slash and the native app refused the deck as "cannot open . files"
        int end = rest.length();
        while (end > 1 && rest.charAt(end - 1) == '/') {
            end--;
        }
        rest = rest.substring(0, end);
        String decoded = decode(rest);
        return decoded == null ? null : "file://" + decoded;
    }

    private static String decode(String s) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '%' && i + 2 < s.length() && hex(s.charAt(i + 1)) >= 0 && hex(s.charAt(i + 2)) >= 0) {
                    out.write(hex(s.charAt(i + 1)) * 16 + hex(s.charAt(i + 2)));
                    i += 2;
                } else {
                    int end = i + 1;
                    if (Character.isHighSurrogate(c) && end < s.length()) {
                        end++;
                    }
                    byte[] b = s.substring(i, end).getBytes("UTF-8");
                    i = end - 1;
                    out.write(b, 0, b.length);
                }
            }
            return new String(out.toByteArray(), "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return null;
        }
    }

    private static int hex(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }
}
