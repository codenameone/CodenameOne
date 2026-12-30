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
package com.codename1.io;

import com.codename1.impl.CodenameOneImplementation;
import com.codename1.util.StringUtil;

import java.util.ArrayList;
import java.util.List;

/// Keeps the files and folders a person picked in a file dialog usable after the app
/// restarts.
///
/// A sandboxed Mac app (every Mac App Store app) may read a file outside its own container
/// only while the person's choice in an Open or Save panel stands, and that choice ends when
/// the app quits. To keep a recent file, or a folder such as a cloud service's synced folder,
/// the app stores a security-scoped bookmark when the person picks it and resolves the
/// bookmark on the next launch. This class does exactly that and nothing else:
///
/// - [#retain(String)] right after a file dialog returned a path stores a grant for it.
/// - [#restore()] once at startup resolves every stored grant, starts access to it, replaces
///   a bookmark the system reports as stale with a fresh one, and follows a file that was
///   moved or renamed to its new path.
/// - [#release(String)] forgets one.
///
/// Where no grant is needed -- the simulator, desktop Java, Windows, Linux, Android, an
/// unsandboxed Mac build, iOS (whose file dialogs hand the app a copy) -- the same calls
/// work and simply remember the paths, so an app is written once against this class and
/// [#isRequired()] only decides how it presents the choice: an app can look for a folder
/// itself where it may, and ask the person to pick it where it may not.
///
/// ```java
/// FileAccessGrants.restore();                     // in start(), before reading recent files
/// OpenFileRequest req = new OpenFileRequest();
/// Display.getInstance().showOpenDialog(req, r -> {
///     if (r != null && !r.isCancelled()) {
///         FileAccessGrants.retain(r.getPath());   // still readable after a restart
///     }
/// });
/// ```
public final class FileAccessGrants {
    private static final String KEY = "cn1.fileAccessGrants";
    private static final char FIELD = '\t';
    private static final char RECORD = '\n';
    private static boolean restored;
    // stored grants the last restore could not open: a file on a drive not connected now
    private static final List<String> UNREADABLE = new ArrayList<String>();

    private FileAccessGrants() {
    }

    private static CodenameOneImplementation impl() {
        return Util.getImplementation();
    }

    /// Whether a file outside the app's own folders stays readable after a restart only
    /// through a grant. True for a sandboxed Mac build, false everywhere else.
    ///
    /// #### Returns
    ///
    /// true when [#retain(String)] is what keeps a picked file usable
    public static boolean isRequired() {
        return impl().isFileAccessGrantRequired();
    }

    /// Stores a grant for a path the person just picked in a file dialog (or opened from the
    /// Finder), so [#restore()] can reopen it on later launches. Call it while the dialog's
    /// access is still in force: in the dialog's callback, not later.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file or folder, as a `FileSystemStorage` path or a plain absolute path
    ///
    /// #### Returns
    ///
    /// true when the grant was stored; false when the platform could not make one, which
    /// on a sandboxed Mac means the path will not be readable after a restart
    public static boolean retain(String path) {
        String p = normalize(path);
        if (p == null) {
            return false;
        }
        String token = impl().createFileAccessGrant(p);
        if (token == null || token.length() == 0) {
            return false;
        }
        List<String[]> all = load();
        remove(all, p);
        UNREADABLE.remove(p);
        all.add(new String[] {p, token});
        save(all);
        return true;
    }

    /// Forgets the grant for a path, after the person removed it from a list or the file
    /// was deleted.
    ///
    /// #### Parameters
    ///
    /// - `path`: the path given to [#retain(String)]
    public static void release(String path) {
        String p = normalize(path);
        if (p == null) {
            return;
        }
        List<String[]> all = load();
        if (remove(all, p)) {
            save(all);
        }
    }

    /// Whether a grant is stored for a path.
    ///
    /// #### Parameters
    ///
    /// - `path`: the path
    ///
    /// #### Returns
    ///
    /// true when [#retain(String)] stored one and it was not released
    public static boolean isRetained(String path) {
        String p = normalize(path);
        if (p == null) {
            return false;
        }
        for (String[] g : load()) {
            if (g[0].equals(p)) {
                return true;
            }
        }
        return false;
    }

    /// The paths a grant is stored for, in the order they were retained, without resolving
    /// anything. After [#restore()] these are the paths that are readable now.
    ///
    /// #### Returns
    ///
    /// the paths
    public static String[] getRetainedPaths() {
        List<String> out = new ArrayList<String>();
        for (String[] g : load()) {
            if (!UNREADABLE.contains(g[0])) {
                out.add(g[0]);
            }
        }
        return out.toArray(new String[out.size()]);
    }

    /// Resolves every stored grant and starts access to it, once per run of the app: later
    /// calls return the same paths without resolving again. A grant that
    /// cannot be opened, such as one for a file on a drive that is not connected, is left out
    /// of the answer and kept for the next launch, until [#release(String)]; a stale one is replaced with a fresh one; a moved file is kept under its new
    /// path.
    ///
    /// #### Returns
    ///
    /// the paths readable now
    public static String[] restore() {
        if (restored) {
            return getRetainedPaths();
        }
        restored = true;
        CodenameOneImplementation impl = impl();
        List<String[]> all = load();
        List<String[]> kept = new ArrayList<String[]>();
        boolean changed = false;
        for (String[] g : all) {
            String[] r = impl.resolveFileAccessGrant(g[1]);
            String path = r == null || r.length == 0 ? null : normalize(r[0]);
            if (path == null) {
                UNREADABLE.add(g[0]);
                kept.add(g);
                continue;
            }
            String token = g[1];
            if (r.length > 1 && r[1] != null && r[1].length() > 0) {
                token = r[1];
            }
            if (!path.equals(g[0]) || !token.equals(g[1])) {
                changed = true;
            }
            remove(kept, path);
            kept.add(new String[] {path, token});
        }
        if (changed) {
            save(kept);
        }
        return getRetainedPaths();
    }

    /// Clears the record that [#restore()] already ran. For tests.
    static void resetForTesting() {
        restored = false;
        UNREADABLE.clear();
    }

    // a file:// path and a bare absolute one name the same file, so both are kept as the
    // file:// form FileSystemStorage answers for; a trailing separator is dropped
    static String normalize(String path) {
        if (path == null) {
            return null;
        }
        String p = path.trim();
        if (p.length() == 0 || p.indexOf(RECORD) >= 0 || p.indexOf(FIELD) >= 0) {
            return null;
        }
        if (p.startsWith("/")) {
            p = "file://" + p;
        }
        while (p.length() > 8 && (p.endsWith("/") || p.endsWith("\\"))) {
            p = p.substring(0, p.length() - 1);
        }
        return p;
    }

    private static boolean remove(List<String[]> all, String path) {
        boolean any = false;
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i)[0].equals(path)) {
                all.remove(i);
                any = true;
            }
        }
        return any;
    }

    private static List<String[]> load() {
        List<String[]> out = new ArrayList<String[]>();
        String s = Preferences.get(KEY, (String) null);
        if (s == null || s.length() == 0) {
            return out;
        }
        for (String line : StringUtil.tokenize(s, RECORD)) {
            int tab = line.indexOf(FIELD);
            if (tab > 0 && tab < line.length() - 1) {
                out.add(new String[] {line.substring(0, tab), line.substring(tab + 1)});
            }
        }
        return out;
    }

    private static void save(List<String[]> all) {
        if (all.isEmpty()) {
            Preferences.delete(KEY);
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (String[] g : all) {
            if (sb.length() > 0) {
                sb.append(RECORD);
            }
            sb.append(g[0]).append(FIELD).append(g[1]);
        }
        Preferences.set(KEY, sb.toString());
    }
}
