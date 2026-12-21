/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.annotations.buildhints;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/// The browser extension of a JavaScript build, checked by the compiler.
///
/// Place this on your application's main class. A JavaScript build writes the extension
/// (`<Main>-extension.zip`, for Chrome, Edge and Firefox) whenever the application has a
/// `com.codename1.extension.ExtensionApplication`, uses
/// `com.codename1.extension.BrowserExtension`, or sets `appUrls` here; the
/// `javascript.extension` build hint set to `false` turns it off. The permissions the
/// extension asks for are derived from the extension APIs the application calls.
///
/// ```java
/// @WebExtension(appUrls = "https://app.example.com/*",
///         guideHosts = {"https://portal.example.org/*", "https://*.example.net/*"})
/// public class MyApplication extends Lifecycle {
/// }
/// ```
///
/// Each pattern is a browser match pattern, `scheme://host/path`, without a port (it matches
/// every port). A pattern that would cover every site is rejected: store review rejects an
/// extension that asks for that, and nothing here needs it.
@Hint(platform = "javascript")
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE)
public @interface WebExtension {

    /// The web application's own pages, as match patterns such as `https://app.example.com/*`.
    /// The extension talks only to pages that match. Required for a companion extension; an
    /// extension with an `ExtensionApplication` needs it only to pair with the web application.
    @Hint(separator = ",")
    String[] appUrls() default {};

    /// The sites guides may run on, as match patterns. The same as `hosts`, which it predates.
    @Hint(separator = ",")
    String[] guideHosts() default {};

    /// The sites the extension may read and drive (`com.codename1.extension.Page`) and run
    /// guides on, granted at install, as match patterns. A tab the user invokes the extension on
    /// is reachable without being listed here.
    @Hint(separator = ",")
    String[] hosts() default {};

    /// Sites the extension may ask the user for at run time
    /// (`Extension.requestHostPermission`), as match patterns. Like the others, a pattern that
    /// covers every site is rejected.
    @Hint(separator = ",")
    String[] optionalHosts() default {};

    /// Keyboard commands, `name:shortcut` pairs such as `toggle:Ctrl+Shift+Y`, delivered to
    /// `ExtensionApplication.onCommand`. A name without a shortcut is a command the user binds
    /// in the browser's settings. At most four.
    @Hint(separator = ",")
    String[] commands() default {};

    /// The extension's name in the store and the toolbar, at most 75 characters. Default: the
    /// application's display name.
    String name() default "";

    /// The store description, at most 132 characters.
    String description() default "";

    /// The extension version: one to four numbers up to 65535, separated by dots. Default: the
    /// numeric start of the application version.
    @Hint(valuePattern = "(0|[1-9][0-9]{0,4})(\\.(0|[1-9][0-9]{0,4})){0,3}")
    String version() default "";

    /// The address the popup's Open button loads. Default: the first `appUrls` pattern, which
    /// must then have no wildcard in its scheme or host.
    @Hint(valuePattern = "https?://.+")
    String startUrl() default "";

    /// The Firefox add-on id, `name@domain` or a `{GUID}`. Default: `<package>@extension`.
    String geckoId() default "";

    /// What the extension declares to Firefox as the data it sends off the device, as Mozilla's
    /// `data_collection_permissions` names it: `none`, or categories such as `websiteContent`
    /// and `personallyIdentifyingInfo`. Guide values reach the application, so an application
    /// that sends them to its server declares what they are. Unset, the build declares `none`.
    @Hint(separator = ",", valuePattern = "[A-Za-z]+(,[A-Za-z]+)*")
    String[] dataCollection() default {};
}
