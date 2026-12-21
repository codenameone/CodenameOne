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
package com.codenameone.office.storage;

import com.codename1.io.FileAccessGrants;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.Preferences;
import com.codename1.io.filechooser.OpenFileRequest;
import com.codename1.ui.CN;
import com.codename1.ui.Display;
import com.codename1.util.SuccessCallback;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// The folders a cloud service's own desktop app keeps in sync on this computer: Google Drive
/// for desktop, OneDrive, Dropbox, iCloud Drive and Box. Each one found is a place to open and
/// save files like any folder on the device, with no sign-in and no client registration --
/// the service's app already did both, and moves the bytes.
///
/// Detection only looks at names, never at file contents, so it costs a few directory
/// listings and downloads nothing.
///
/// A sandboxed build (the Mac App Store one) may not look around the home folder, so there
/// nothing is detected: the person connects each folder once with [#connect(String, SuccessCallback)],
/// which opens the folder panel at the place the services keep them, and the grant that panel
/// gives is kept with `FileAccessGrants` and restored on every launch. Everywhere else the
/// folders are found by themselves, and a connected folder is listed beside them.
public final class SyncedFolders {
    /// Google Drive's service key, the same one the sidebar's sign-in entry uses.
    public static final String GOOGLE = "google";
    /// OneDrive's service key.
    public static final String MICROSOFT = "microsoft";
    /// Dropbox's service key.
    public static final String DROPBOX = "dropbox";
    /// iCloud Drive's service key.
    public static final String ICLOUD = "icloud";
    /// Box's service key.
    public static final String BOX = "box";
    /// A folder the person connected that belongs to none of the services.
    public static final String FOLDER = "folder";

    // the folders connected through the folder panel, one path per line
    private static final String CONNECTED = "office.syncedFolders";

    /// The prefix of a synced folder's place key: the rest is its path.
    public static final String KEY_PREFIX = "synced:";

    /// One synced folder that was found.
    public static final class Folder {
        final String service;
        final String account;
        final String path;
        final String label;

        Folder(String service, String account, String path, String label) {
            this.service = service;
            this.account = account;
            this.path = path;
            this.label = label;
        }

        /// The service: [#GOOGLE], [#MICROSOFT], [#DROPBOX], [#ICLOUD] or [#BOX].
        ///
        /// #### Returns
        ///
        /// the key
        public String getService() {
            return service;
        }

        /// The account the service's app is signed in to, as its folder names it.
        ///
        /// #### Returns
        ///
        /// the account, or null when the folder does not say
        public String getAccount() {
            return account;
        }

        /// The folder, as a `FileSystemStorage` path ending in a separator.
        ///
        /// #### Returns
        ///
        /// the path
        public String getPath() {
            return path;
        }

        /// The name shown in the sidebar: the service, and the account when known.
        ///
        /// #### Returns
        ///
        /// the label
        public String getLabel() {
            return label;
        }

        /// What `useStorage` receives for this folder.
        ///
        /// #### Returns
        ///
        /// the place key
        public String getKey() {
            return KEY_PREFIX + path;
        }
    }

    /// What detection reads: a directory's names, and whether a path is a directory. The
    /// device's file system in the app, a temporary tree in the tests.
    public interface Probe {
        /// Whether `path` is an existing directory.
        ///
        /// #### Parameters
        ///
        /// - `path`: the path
        ///
        /// #### Returns
        ///
        /// true for a directory
        boolean isDirectory(String path);

        /// The names inside a directory.
        ///
        /// #### Parameters
        ///
        /// - `path`: the directory, ending in a separator
        ///
        /// #### Returns
        ///
        /// the names, empty when it cannot be read
        String[] list(String path);
    }

    private SyncedFolders() {
    }

    /// The service's name as a person knows it.
    ///
    /// #### Parameters
    ///
    /// - `service`: a service key
    ///
    /// #### Returns
    ///
    /// the name
    public static String serviceName(String service) {
        if (GOOGLE.equals(service)) {
            return "Google Drive";
        }
        if (MICROSOFT.equals(service)) {
            return "OneDrive";
        }
        if (DROPBOX.equals(service)) {
            return "Dropbox";
        }
        if (ICLOUD.equals(service)) {
            return "iCloud Drive";
        }
        if (FOLDER.equals(service)) {
            return "Folder";
        }
        return "Box";
    }

    /// The device's file system as a [Probe].
    ///
    /// #### Returns
    ///
    /// the probe
    public static Probe deviceProbe() {
        return new DeviceProbe();
    }

    /// The person's home folder, as a `FileSystemStorage` path ending in `/`: the
    /// `office.home` property when set, else the part of the app's own home that names the
    /// user's folder (`/Users/name/`, `/home/name/`, `C:/Users/name/`). The ports keep the
    /// app's files under it -- in a container inside it on a sandboxed Mac -- and the device
    /// class library has no `user.home` to ask.
    ///
    /// #### Returns
    ///
    /// the home folder, or null where there is none (a phone, the browser)
    public static String home() {
        String set = CN.getProperty("office.home", null);
        if (set != null && set.length() > 0) {
            return set.endsWith("/") ? set : set + "/";
        }
        return homeOf(FileSystemStorage.getInstance().getAppHomePath());
    }

    /// The user's folder inside an app home path.
    ///
    /// #### Parameters
    ///
    /// - `appHome`: the app's home path
    ///
    /// #### Returns
    ///
    /// the user's folder ending in `/`, or null when the path is not under one
    static String homeOf(String appHome) {
        if (appHome == null) {
            return null;
        }
        String p = appHome.replace('\\', '/');
        String[] roots = {"/Users/", "/home/"};
        for (String r : roots) {
            int at = p.indexOf(r);
            if (at >= 0) {
                int end = p.indexOf('/', at + r.length());
                if (end > at + r.length()) {
                    return p.substring(0, end + 1);
                }
            }
        }
        return null;
    }

    /// Every synced folder on this device.
    ///
    /// #### Returns
    ///
    /// the folders, Google Drive first; empty where there is no home folder
    public static List<Folder> detect() {
        String home = home();
        List<Folder> out = home == null || needsGrant() ? new ArrayList<Folder>() : detect(home, deviceProbe());
        for (Folder f : connected()) {
            boolean dup = false;
            for (Folder o : out) {
                dup |= o.path.equals(f.path);
            }
            if (!dup) {
                out.add(f);
            }
        }
        return out;
    }

    /// Whether folders can only be connected, not found: a sandboxed build, or the
    /// `office.sandboxed` property set to `true` (to try the connect flow in the simulator).
    ///
    /// #### Returns
    ///
    /// true when [#connect(String, SuccessCallback)] is the only way a folder appears
    public static boolean needsGrant() {
        return FileAccessGrants.isRequired() || "true".equals(CN.getProperty("office.sandboxed", null));
    }

    /// The folders connected through [#connect(String, SuccessCallback)] that are still usable:
    /// on a sandboxed build, the ones whose grant `FileAccessGrants.restore()` kept.
    ///
    /// #### Returns
    ///
    /// the folders, in the order they were connected
    public static List<Folder> connected() {
        List<Folder> out = new ArrayList<Folder>();
        String all = Preferences.get(CONNECTED, "");
        boolean grants = FileAccessGrants.isRequired();
        for (String line : com.codename1.util.StringUtil.tokenize(all, '\n')) {
            String p = folderPath(line);
            if (p != null && (!grants || FileAccessGrants.isRetained(p))) {
                out.add(classify(p));
            }
        }
        return out;
    }

    /// Where the folder panel opens for a service: the folder the service's app keeps its
    /// files under, so the person only has to pick theirs.
    ///
    /// #### Parameters
    ///
    /// - `home`: the home folder, ending in `/`
    /// - `service`: a service key
    ///
    /// #### Returns
    ///
    /// the folder to open the panel at
    public static String startFolder(String home, String service) {
        if (ICLOUD.equals(service)) {
            return home + "Library/Mobile Documents/com~apple~CloudDocs/";
        }
        if (FOLDER.equals(service)) {
            return home;
        }
        // macOS File Provider: every current Google Drive, OneDrive, Dropbox and Box app
        return home + "Library/CloudStorage/";
    }

    /// Connects a synced folder: opens the folder panel at the service's place, keeps access
    /// to the folder picked (across restarts on a sandboxed build) and lists it from now on.
    /// Cancelling is not an error; the callback then receives null.
    ///
    /// #### Parameters
    ///
    /// - `service`: the service the person is connecting, [#FOLDER] for any folder
    /// - `done`: receives the connected folder, or null when the panel was cancelled
    public static void connect(String service, final SuccessCallback<Folder> done) {
        String home = home();
        OpenFileRequest req = new OpenFileRequest()
                .title(FOLDER.equals(service) ? "Choose a folder" : "Choose your " + serviceName(service) + " folder")
                .directories(true);
        if (home != null) {
            req.initialDirectory(startFolder(home, service));
        }
        Display.getInstance().showOpenDialog(req, result -> {
            if (result == null || result.isCancelled() || result.getPath() == null) {
                done.onSucess(null);
                return;
            }
            done.onSucess(remember(result.getPath()));
        });
    }

    /// Lists a folder the person picked as a connected one and keeps access to it.
    ///
    /// #### Parameters
    ///
    /// - `picked`: the folder, as the folder panel answered it
    ///
    /// #### Returns
    ///
    /// the folder, named after the service it belongs to
    public static Folder remember(String picked) {
        String p = folderPath(picked);
        if (p == null) {
            return null;
        }
        FileAccessGrants.retain(p);
        StringBuilder sb = new StringBuilder();
        for (String line : com.codename1.util.StringUtil.tokenize(Preferences.get(CONNECTED, ""), '\n')) {
            String q = folderPath(line);
            if (q != null && !q.equals(p)) {
                sb.append(q).append('\n');
            }
        }
        sb.append(p);
        Preferences.set(CONNECTED, sb.toString());
        return classify(p);
    }

    /// Stops listing a connected folder and lets go of its grant.
    ///
    /// #### Parameters
    ///
    /// - `path`: the folder's path
    public static void disconnect(String path) {
        String p = folderPath(path);
        if (p == null) {
            return;
        }
        FileAccessGrants.release(p);
        StringBuilder sb = new StringBuilder();
        for (String line : com.codename1.util.StringUtil.tokenize(Preferences.get(CONNECTED, ""), '\n')) {
            String q = folderPath(line);
            if (q != null && !q.equals(p)) {
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(q);
            }
        }
        Preferences.set(CONNECTED, sb.toString());
    }

    // "/Users/pat/Dropbox" or "file:///Users/pat/Dropbox/" -> "file:///Users/pat/Dropbox/"
    static String folderPath(String path) {
        if (path == null) {
            return null;
        }
        String p = path.trim().replace('\\', '/');
        if (p.length() == 0) {
            return null;
        }
        if (p.startsWith("/")) {
            p = "file://" + p;
        }
        return p.endsWith("/") ? p : p + "/";
    }

    /// Names a folder after the service it belongs to, from its path alone.
    ///
    /// #### Parameters
    ///
    /// - `path`: the folder, ending in `/`
    ///
    /// #### Returns
    ///
    /// the folder; [#FOLDER] when it belongs to no service
    /// The service of a saved place key, such as a Dropbox folder's, for asking to
    /// reconnect it by name.
    ///
    /// #### Parameters
    ///
    /// - `key`: a key from `Folder.getKey()`
    ///
    /// #### Returns
    ///
    /// the service, or null when the key names no synced folder
    public static String serviceOfKey(String key) {
        if (key == null || !key.startsWith(KEY_PREFIX) || key.length() == KEY_PREFIX.length()) {
            return null;
        }
        return classify(key.substring(KEY_PREFIX.length())).getService();
    }

    static Folder classify(String path) {
        String cs = "/Library/CloudStorage/";
        int at = path.indexOf(cs);
        if (at >= 0) {
            int end = path.indexOf('/', at + cs.length());
            String n = end < 0 ? path.substring(at + cs.length()) : path.substring(at + cs.length(), end);
            String acct = account(n);
            String service = n.startsWith("GoogleDrive") ? GOOGLE : n.startsWith("OneDrive") ? MICROSOFT
                    : n.startsWith("Dropbox") ? DROPBOX : n.startsWith("Box") ? BOX : null;
            if (service != null) {
                if (GOOGLE.equals(service) && path.endsWith("/Shared drives/")) {
                    return new Folder(GOOGLE, acct, path, "Shared drives" + (acct == null ? "" : " (" + acct + ")"));
                }
                return folder(service, acct, path);
            }
        }
        if (path.indexOf("/Library/Mobile Documents/com~apple~CloudDocs/") >= 0) {
            return folder(ICLOUD, null, path);
        }
        String name = path.substring(0, path.length() - 1);
        name = name.substring(name.lastIndexOf('/') + 1);
        if ("Google Drive".equals(name) || "My Drive".equals(name)) {
            return folder(GOOGLE, null, path);
        }
        if ("OneDrive".equals(name) || name.startsWith("OneDrive - ")) {
            return folder(MICROSOFT, name.length() > 11 ? name.substring(11) : null, path);
        }
        if ("Dropbox".equals(name)) {
            return folder(DROPBOX, null, path);
        }
        if ("Box".equals(name)) {
            return folder(BOX, null, path);
        }
        if ("iCloudDrive".equals(name) || "iCloud Drive".equals(name)) {
            return folder(ICLOUD, null, path);
        }
        return new Folder(FOLDER, null, path, name.length() == 0 ? "Folder" : name);
    }

    /// Every synced folder under a home folder.
    ///
    /// #### Parameters
    ///
    /// - `home`: the home folder, ending in `/`
    /// - `probe`: what reads the file system
    ///
    /// #### Returns
    ///
    /// the folders: Google Drive, OneDrive, Dropbox, iCloud Drive, Box, in that order
    public static List<Folder> detect(String home, Probe probe) {
        List<Folder> google = new ArrayList<Folder>();
        List<Folder> onedrive = new ArrayList<Folder>();
        List<Folder> dropbox = new ArrayList<Folder>();
        List<Folder> icloud = new ArrayList<Folder>();
        List<Folder> box = new ArrayList<Folder>();
        // macOS File Provider: every service mounts under ~/Library/CloudStorage, one
        // folder per account, named Service-account
        String cs = home + "Library/CloudStorage/";
        if (probe.isDirectory(cs)) {
            for (String n : sorted(probe.list(cs))) {
                String dir = cs + n + "/";
                if (!probe.isDirectory(dir)) {
                    continue;
                }
                if (n.startsWith("GoogleDrive")) {
                    String acct = account(n);
                    // Drive for desktop mounts the drive itself one level down
                    addGoogle(google, dir, acct, probe);
                } else if (n.startsWith("OneDrive")) {
                    onedrive.add(folder(MICROSOFT, account(n), dir));
                } else if (n.startsWith("Dropbox")) {
                    dropbox.add(folder(DROPBOX, account(n), dir));
                } else if (n.startsWith("Box")) {
                    box.add(folder(BOX, account(n), dir));
                }
            }
        }
        // the older layouts, and Windows and Linux: a folder straight in the home folder
        if (google.isEmpty() && probe.isDirectory(home + "Google Drive/")) {
            addGoogle(google, home + "Google Drive/", null, probe);
        }
        if (google.isEmpty() && isWindows(home)
                && probe.isDirectory(windowsDrive(home, "G") + "My Drive/")) {
            // Drive for desktop on Windows is a virtual drive, G: unless the person moved it
            google.add(folder(GOOGLE, null, windowsDrive(home, "G") + "My Drive/"));
        }
        if (onedrive.isEmpty()) {
            for (String n : sorted(probe.list(home))) {
                // OneDrive on Windows: "OneDrive" for a personal account, "OneDrive - Org" for work
                if (("OneDrive".equals(n) || n.startsWith("OneDrive - ")) && probe.isDirectory(home + n + "/")) {
                    onedrive.add(folder(MICROSOFT, n.length() > 11 ? n.substring(11) : null, home + n + "/"));
                }
            }
        }
        if (dropbox.isEmpty() && probe.isDirectory(home + "Dropbox/")) {
            dropbox.add(folder(DROPBOX, null, home + "Dropbox/"));
        }
        if (box.isEmpty() && probe.isDirectory(home + "Box/")) {
            box.add(folder(BOX, null, home + "Box/"));
        }
        String docs = home + "Library/Mobile Documents/com~apple~CloudDocs/";
        if (probe.isDirectory(docs)) {
            icloud.add(folder(ICLOUD, null, docs));
        } else if (probe.isDirectory(home + "iCloudDrive/")) {
            icloud.add(folder(ICLOUD, null, home + "iCloudDrive/"));
        }
        List<Folder> out = new ArrayList<Folder>(google);
        out.addAll(onedrive);
        out.addAll(dropbox);
        out.addAll(icloud);
        out.addAll(box);
        return out;
    }

    /// The synced folders of one service.
    ///
    /// #### Parameters
    ///
    /// - `all`: what [#detect()] found
    /// - `service`: the service key
    ///
    /// #### Returns
    ///
    /// that service's folders
    public static List<Folder> of(List<Folder> all, String service) {
        List<Folder> out = new ArrayList<Folder>();
        for (Folder f : all) {
            if (f.service.equals(service)) {
                out.add(f);
            }
        }
        return out;
    }

    // "C:/Users/pat/" or "file:///C:/Users/pat/": a drive letter, then a colon
    static boolean isWindows(String home) {
        String p = home.startsWith("file:") ? home.substring(5) : home;
        while (p.startsWith("/")) {
            p = p.substring(1);
        }
        return p.length() > 2 && p.charAt(1) == ':' && Character.isLetter(p.charAt(0));
    }

    // "C:/Users/pat/" (or "file:///C:/Users/pat/") -> the same prefix with drive letter d
    private static String windowsDrive(String home, String d) {
        int colon = home.indexOf(':', home.startsWith("file:") ? 5 : 0);
        // the drive letter sits just before the colon
        return home.substring(0, colon - 1) + d + ":/";
    }

    private static void addGoogle(List<Folder> out, String dir, String acct, Probe probe) {
        boolean any = false;
        if (probe.isDirectory(dir + "My Drive/")) {
            out.add(folder(GOOGLE, acct, dir + "My Drive/"));
            any = true;
        }
        if (probe.isDirectory(dir + "Shared drives/")) {
            out.add(new Folder(GOOGLE, acct, dir + "Shared drives/",
                    "Shared drives" + (acct == null ? "" : " (" + acct + ")")));
            any = true;
        }
        if (!any) {
            out.add(folder(GOOGLE, acct, dir));
        }
    }

    private static Folder folder(String service, String account, String path) {
        String name = serviceName(service);
        return new Folder(service, account, path, account == null ? name : name + " (" + account + ")");
    }

    // "GoogleDrive-pat@example.com" -> "pat@example.com"; "Dropbox" -> null
    static String account(String folderName) {
        int dash = folderName.indexOf('-');
        if (dash < 0 || dash == folderName.length() - 1) {
            return null;
        }
        String a = folderName.substring(dash + 1).trim();
        return a.length() == 0 ? null : a;
    }

    private static String[] sorted(String[] names) {
        if (names == null) {
            return new String[0];
        }
        String[] out = new String[names.length];
        System.arraycopy(names, 0, out, 0, names.length);
        // insertion sort: a handful of names, and the device library has no collator
        for (int i = 1; i < out.length; i++) {
            String k = out[i];
            int j = i - 1;
            while (j >= 0 && out[j].compareTo(k) > 0) {
                out[j + 1] = out[j];
                j--;
            }
            out[j + 1] = k;
        }
        return out;
    }

    private static final class DeviceProbe implements Probe {
        @Override
        public boolean isDirectory(String path) {
            try {
                FileSystemStorage fs = FileSystemStorage.getInstance();
                return fs.exists(path) && fs.isDirectory(path);
            } catch (RuntimeException e) { //NOPMD AvoidCatchingGenericException - a port that refuses the path answers no
                return false;
            }
        }

        @Override
        public String[] list(String path) {
            try {
                String[] n = FileSystemStorage.getInstance().listFiles(path);
                if (n == null) {
                    return new String[0];
                }
                // some ports answer full paths or trail a separator on folders
                for (int i = 0; i < n.length; i++) {
                    String s = n[i];
                    if (s.startsWith(path)) {
                        s = s.substring(path.length());
                    }
                    while (s.endsWith("/") || s.endsWith("\\")) {
                        s = s.substring(0, s.length() - 1);
                    }
                    n[i] = s;
                }
                return n;
            } catch (IOException e) {
                return new String[0];
            } catch (RuntimeException e) { //NOPMD AvoidCatchingGenericException - a port that refuses the path answers nothing
                return new String[0];
            }
        }
    }
}
