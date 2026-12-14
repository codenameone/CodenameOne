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
        List<HomeScreen.Place> out = new ArrayList<HomeScreen.Place>();
        out.add(new HomeScreen.Place(GOOGLE, googleSignedIn ? "Google Drive" : "Google Drive (sign in)",
                FontImage.MATERIAL_CLOUD).location());
        out.add(new HomeScreen.Place(MICROSOFT, microsoftSignedIn ? "OneDrive" : "OneDrive (sign in)",
                FontImage.MATERIAL_CLOUD_QUEUE).location());
        out.add(new HomeScreen.Place(ADD_ACCOUNT, "Add Account...", FontImage.MATERIAL_PERSON_ADD).location());
        return out;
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

    /// The first-use explanation shown before the service's sign-in page opens.
    ///
    /// #### Parameters
    ///
    /// - `key`: `GOOGLE` or `MICROSOFT`
    ///
    /// #### Returns
    ///
    /// the dialog's title and body
    public static String[] signInGuide(String key) {
        String name = serviceName(key);
        String account = GOOGLE.equals(key) ? "Google account (the one you use for Google Docs)"
                : "Microsoft account (the one you use for Office 365)";
        return new String[] {"Open files from " + name,
            "Quantum Office opens your " + name + " files where they are, in Word, Excel and "
                + "PowerPoint formats as well as Google Docs, Sheets and Slides, and saves your "
                + "changes back to them.\n\n"
                + "1. Press Continue: your browser opens the " + name + " sign-in page.\n"
                + "2. Sign in with your " + account + " and allow access to your files.\n"
                + "3. Come back here: your " + name + " files are listed. Pick one to open it.\n\n"
                + "This goes straight from this device to " + name + ", the way a browser does: no "
                + "Quantum Office server is involved. Only a sign-in token is kept, in this "
                + "device's secure storage."};
    }

    /// What is said when this copy of the app has no sign-in registered with the service.
    ///
    /// #### Parameters
    ///
    /// - `key`: `GOOGLE` or `MICROSOFT`
    ///
    /// #### Returns
    ///
    /// the dialog's title and body
    public static String[] notConfigured(String key) {
        String name = serviceName(key);
        String console = GOOGLE.equals(key) ? "the Google Cloud console" : "the Microsoft Entra admin center";
        return new String[] {name + " is not set up",
            "This copy of Quantum Office has no " + name + " client id, so it cannot sign in "
                + "there.\n\n"
                + "Register an OAuth client for an installed (desktop or mobile) app in " + console
                + ", then build Quantum Office with the build hint codename1.arg.office." + key
                + ".clientId set to its id. Sign-in then runs on this device alone; no server is "
                + "needed. Until then, download the file from " + name + " and open it with File > Open."};
    }
}
