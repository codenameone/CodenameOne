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
package com.codename1.annotations.settings;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/// Marks a class whose static fields annotated `Preference`, and static
/// methods annotated `PreferenceAction`, are application settings.
///
/// The build generates the registrations, without reflection, and runs them
/// before the application starts: every field is then loaded from
/// `com.codename1.io.Preferences`, kept up to date when the value changes and
/// listed in the screen `com.codename1.settings.Settings#show()` opens.
///
/// ```java
/// @PreferenceGroup("Network")
/// public class NetworkPrefs {
///     @Preference(title = "Download over cellular")
///     public static boolean cellular = true;
///
///     @Preference(title = "Verbose logging", visibility = SettingVisibility.DEBUG)
///     public static boolean verbose;
///
///     @PreferenceAction(title = "Clear cache")
///     public static void clearCache() {
///         // ...
///     }
/// }
/// ```
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE)
public @interface PreferenceGroup {
    /// The section title in the settings screen; empty lists the settings in
    /// the general section.
    String value() default "";

    /// Where the section goes relative to the other annotated classes; lower
    /// comes first.
    int order() default 0;
}
