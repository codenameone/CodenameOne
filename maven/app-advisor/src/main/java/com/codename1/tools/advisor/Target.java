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
package com.codename1.tools.advisor;

/// A platform an application is built for.
public enum Target {
    /// iPhone and iPad, through the App Store.
    IOS("iOS", "App Store"),
    /// Phones and tablets, through Google Play.
    ANDROID("Android", "Google Play"),
    /// Apple Watch and Wear OS.
    WATCH("Watch", "App Store and Google Play"),
    /// Apple TV and Android TV.
    TV("TV", "App Store and Google Play"),
    /// macOS.
    MAC("Mac", "Mac App Store or notarized download"),
    /// Windows.
    WINDOWS("Windows", "Microsoft Store or download"),
    /// Linux.
    LINUX("Linux", "Download"),
    /// The browser.
    WEB("Web", "Browser");

    private final String label;
    private final String store;

    Target(String label, String store) {
        this.label = label;
        this.store = store;
    }

    /// The name to show.
    public String label() {
        return label;
    }

    /// Where its users get the application.
    public String store() {
        return store;
    }
}
