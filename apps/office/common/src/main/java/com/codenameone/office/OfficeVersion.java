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

/// The release identity: the version people see, the build number stores and updaters
/// compare, and the notices the About box shows.
///
/// `VERSION` and `BUILD` must equal `codename1.version` and
/// `codename1.arg.ios.bundleVersion` (and `codename1.arg.android.versionCode`) in
/// `codenameone_settings.properties`, which stamp the installed bundle;
/// `OfficeVersionTest` holds them together. A release raises `BUILD` by one in all of
/// them, and `VERSION` when it ships new features.
public final class OfficeVersion {
    /// The version people see, such as in the About box and the bundle's short version.
    /// A number with one point: the build reads `codename1.version` as a decimal, and
    /// `1.0.0` fails it.
    public static final String VERSION = "1.0";

    /// The build number: it rises with every published build, whatever the version.
    public static final int BUILD = 1;

    /// Whether this is a public beta. While it is, the app says so wherever it names
    /// itself: a badge beside the name on the home screen and in the side menu, and the
    /// version line in About and Settings. Clearing it removes every mark.
    public static final boolean BETA = true;

    /// The license the app is distributed under.
    public static final String LICENSE = "GNU General Public License, version 2, with the Classpath "
            + "Exception (GPL+CPE).";

    /// The third-party software the app ships, with its license. The full texts are in the
    /// NOTICE file of the source distribution.
    public static final String NOTICES = "Quantum Office is built with Codename One, which includes:\n"
            + "- Adobe Core 14 font metrics (Adobe's AFM terms), the Adobe Glyph List and Adobe "
            + "CMap resources (BSD 3-Clause), used for PDF export\n"
            + "- digit generation adapted from OpenJDK's FloatingDecimal (GPL 2 with the "
            + "Classpath Exception)\n"
            + "- libsecp256k1 and ed25519-donna, the native crypto kernels (MIT and public "
            + "domain)";

    private OfficeVersion() {
    }

    /// The version and build in one line, as the About box shows it.
    ///
    /// #### Returns
    ///
    /// for example `Version 1.0 Beta (build 1)`
    public static String describe() {
        return "Version " + VERSION + (BETA ? " Beta" : "") + " (build " + BUILD + ")";
    }
}
