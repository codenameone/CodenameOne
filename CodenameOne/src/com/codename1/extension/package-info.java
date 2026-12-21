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

/// Browser extensions for Codename One web applications.
///
/// A Codename One application deployed to the browser with the JavaScript port is a tab. Once
/// the tab closes it has no presence: no toolbar badge, no glanceable status, and no way to help
/// the user on another site. The companion extension the build produces (the
/// `javascript.extension` build hint) adds those, and this package is how the application drives
/// it. No application code runs inside the extension: the extension is a generic host that the
/// web application configures at run time, so a new feature never needs a new extension release.
///
/// - **Presence.** `BrowserExtension.setBadge(String, int)` sets the toolbar badge, which stays
///   while the application's tabs are closed.
/// - **Surfaces.** On the JavaScript port the `com.codename1.surfaces` API renders into the
///   extension popup when the extension is installed: a published widget timeline or a running
///   live activity is what the popup shows, and a tapped action reaches the application through
///   the usual `SurfaceActionHandler`. Code written for home-screen widgets needs no change.
/// - **Guides.** A `Guide` walks the user through a task on another web site, one `GuideStep` at a
///   time. The extension highlights what to click, reads values off the page with a `Locator`,
///   collects files and typed input, and returns the values to the application once the user has
///   reviewed them. The user always does the clicking; a guide never submits a form on its own.
///
/// ```java
/// Guide guide = new Guide("api-key", "Create an API key", "https://dashboard.example.com/keys")
///         .addStep(new GuideStep("open", "Open the keys page")
///                 .setText("Click New key.")
///                 .setHighlight(Locator.role("button", "New key"))
///                 .setWaitFor(Locator.label("Key ID")))
///         .addStep(new GuideStep("copy", "Copy the key")
///                 .addExtract("keyId", Locator.label("Key ID")));
/// if (BrowserExtension.isInstalled()) {
///     BrowserExtension.startGuide(guide, new GuideListener() {
///         public void stepChanged(GuideSession session, int step) {
///         }
///
///         public void completed(GuideSession session, java.util.Map<String, String> values) {
///             Log.p("Key ID: " + values.get("keyId"));
///         }
///
///         public void cancelled(GuideSession session, String reason) {
///         }
///     });
/// }
/// ```
///
/// Every method is a safe no-op on a platform without an extension, so shared code needs no
/// platform checks beyond `BrowserExtension.isInstalled()`.
package com.codename1.extension;
