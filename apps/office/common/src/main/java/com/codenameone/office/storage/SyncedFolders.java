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

import com.codename1.io.FileSystemStorage;
import com.codename1.ui.CN;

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
        return home == null ? new ArrayList<Folder>() : detect(home, deviceProbe());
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
