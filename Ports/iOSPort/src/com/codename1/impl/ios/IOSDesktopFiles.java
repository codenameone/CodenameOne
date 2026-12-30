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
package com.codename1.impl.ios;

/// What the native Mac port asks the system about files: security-scoped bookmarks and the
/// default application of a document type. The natives are `IOSNative`'s, which is this
/// package's own; iOS needs neither, since its document picker imports a copy.
public final class IOSDesktopFiles {
    private IOSDesktopFiles() {
    }

    /// Whether the App Sandbox is on, so that a picked file needs a bookmark to be read later.
    public static boolean isSandboxed() {
        return IOSImplementation.nativeInstance.isAppSandboxed();
    }

    /// A bookmark for a `file://` or plain path, or null.
    public static String bookmark(String path) {
        return IOSImplementation.nativeInstance.createSecurityScopedBookmark(
                path != null && path.startsWith("file://") ? path.substring(7) : path);
    }

    /// The path a bookmark leads to and the bookmark that replaces a stale one, or null when it
    /// leads nowhere now.
    public static String[] resolve(String token) {
        String r = IOSImplementation.nativeInstance.resolveSecurityScopedBookmark(token);
        if (r == null || r.length() < 2) {
            return null;
        }
        boolean stale = r.charAt(0) == '1';
        String rest = r.substring(1);
        String fresh = null;
        int nl = rest.indexOf('\n');
        if (nl >= 0) {
            fresh = rest.substring(nl + 1);
            rest = rest.substring(0, nl);
        }
        return new String[] {"file://" + rest, stale ? fresh : null};
    }

    /// Whether the system can be asked about default applications.
    public static boolean isDefaultHandlerSupported() {
        return IOSImplementation.nativeInstance.isDefaultHandlerSupported();
    }

    /// Whether this application opens documents of the type.
    public static boolean isDefaultHandler(String type) {
        return type != null && isDefaultHandlerSupported()
                && IOSImplementation.nativeInstance.isDefaultHandlerFor(type);
    }

    /// Asks for this application to open documents of the types; true when any was asked for.
    public static boolean setDefaultHandler(String[] types) {
        if (types == null || !isDefaultHandlerSupported()) {
            return false;
        }
        boolean asked = false;
        for (String type : types) {
            if (type != null && IOSImplementation.nativeInstance.setDefaultHandlerFor(type)) {
                asked = true;
            }
        }
        return asked;
    }
}
