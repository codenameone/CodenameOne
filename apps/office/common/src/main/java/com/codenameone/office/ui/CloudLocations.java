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
package com.codenameone.office.ui;

import com.codename1.ui.FontImage;

import java.util.ArrayList;
import java.util.List;

/// The cloud places a file can be opened from -- Google Drive and OneDrive -- and the words
/// that walk a person through signing in to one the first time. Both are always offered: a
/// place hidden until a deployment configured it was a feature nobody could find.
public final class CloudLocations {
    /// Google Drive's key, as [HomeScreen.Host#useStorage] receives it.
    public static final String GOOGLE = "google";
    /// The place key of the files shared with the signed-in Google account.
    public static final String GOOGLE_SHARED = "google-shared";
    /// OneDrive's key.
    public static final String MICROSOFT = "microsoft";
    /// The sidebar's Add Account entry.
    public static final String ADD_ACCOUNT = "addAccount";

    private CloudLocations() {
    }

    /// The Locations section of the sidebar: the two clouds, signed in or not, then Add Account.
    ///
    /// #### Parameters
    ///
    /// - `googleSignedIn`: whether a Google account is signed in
    /// - `microsoftSignedIn`: whether a Microsoft account is signed in
    ///
    /// #### Returns
    ///
    /// the places, in order
    public static List<HomeScreen.Place> places(boolean googleSignedIn, boolean microsoftSignedIn) {
        return places(googleSignedIn, microsoftSignedIn,
                new ArrayList<com.codenameone.office.storage.SyncedFolders.Folder>());
    }

    /// The Locations section with the folders the services' desktop apps keep in sync. A
    /// synced folder needs no sign-in, so it comes first and replaces its service's
    /// sign-in entry; a service with neither keeps the entry, which for Google Drive opens
    /// the guide that installs Drive for desktop.
    ///
    /// #### Parameters
    ///
    /// - `googleSignedIn`: whether a Google account is signed in
    /// - `microsoftSignedIn`: whether a Microsoft account is signed in
    /// - `synced`: the synced folders on this device
    ///
    /// #### Returns
    ///
    /// the places, in order
    public static List<HomeScreen.Place> places(boolean googleSignedIn, boolean microsoftSignedIn,
            List<com.codenameone.office.storage.SyncedFolders.Folder> synced) {
        List<HomeScreen.Place> out = new ArrayList<HomeScreen.Place>();
        boolean googleSynced = false;
        boolean microsoftSynced = false;
        for (com.codenameone.office.storage.SyncedFolders.Folder f : synced) {
            googleSynced |= GOOGLE.equals(f.getService());
            microsoftSynced |= MICROSOFT.equals(f.getService());
            out.add(new HomeScreen.Place(f.getKey(), f.getLabel(), icon(f.getService())).location());
        }
        if (googleSignedIn || !googleSynced) {
            out.add(new HomeScreen.Place(GOOGLE, googleSignedIn ? "Google Drive" : "Google Drive (sign in)",
                    FontImage.MATERIAL_CLOUD).location());
        }
        if (googleSignedIn) {
            // Drive's own "Shared with me": what others shared, which My Drive does not list
            out.add(new HomeScreen.Place(GOOGLE_SHARED, "Shared with me", FontImage.MATERIAL_FOLDER_SHARED).location());
        }
        if (microsoftSignedIn || !microsoftSynced) {
            out.add(new HomeScreen.Place(MICROSOFT, microsoftSignedIn ? "OneDrive" : "OneDrive (sign in)",
                    FontImage.MATERIAL_CLOUD_QUEUE).location());
        }
        out.add(new HomeScreen.Place(ADD_ACCOUNT, "Add Account...", FontImage.MATERIAL_PERSON_ADD).location());
        return out;
    }

    // the sidebar icon of a synced folder's service
    static char icon(String service) {
        if (GOOGLE.equals(service)) {
            return FontImage.MATERIAL_ADD_TO_DRIVE;
        }
        if (MICROSOFT.equals(service)) {
            return FontImage.MATERIAL_CLOUD_QUEUE;
        }
        if ("icloud".equals(service)) {
            return FontImage.MATERIAL_CLOUD_CIRCLE;
        }
        return FontImage.MATERIAL_FOLDER_SHARED;
    }

    /// The service's name as a person knows it.
    ///
    /// #### Parameters
    ///
    /// - `key`: `GOOGLE` or `MICROSOFT`
    ///
    /// #### Returns
    ///
    /// the name
    public static String serviceName(String key) {
        return GOOGLE.equals(key) ? "Google Drive" : "OneDrive";
    }

    /// The menu entry that opens a file from the service.
    ///
    /// #### Parameters
    ///
    /// - `key`: `GOOGLE` or `MICROSOFT`
    ///
    /// #### Returns
    ///
    /// the entry's title
    public static String openTitle(String key) {
        return "Open from " + serviceName(key) + "...";
    }
}
