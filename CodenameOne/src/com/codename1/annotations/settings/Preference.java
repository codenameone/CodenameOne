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

/// Makes a static field of a `PreferenceGroup` class an application setting.
///
/// The field's initial value is the default. At startup the field is loaded
/// from `com.codename1.io.Preferences`, and every change -- from the settings
/// screen or from `Preferences.set` -- is written back to it, so the
/// application simply reads the field.
///
/// The control follows the field's type: a switch for `boolean`, a picker for
/// `int` (within `min` and `max`), a numeric field for `double`, a text field
/// for `String`, and a picker for a `String` with `choices` or for an enum.
/// The field must be static, not private and not final.
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.FIELD)
public @interface Preference {
    /// The `Preferences` key. Empty means `<ClassName>.<fieldName>`. Name an
    /// existing key to take over a value an older version of the application
    /// stored.
    String key() default "";

    /// What the settings screen shows. Empty means the field name.
    String title() default "";

    /// A longer explanation shown under the title.
    String description() default "";

    /// Who sees the setting.
    SettingVisibility visibility() default SettingVisibility.NORMAL;

    /// The position within the section; lower comes first.
    int order() default 0;

    /// The smallest value of an `int` or `double` field. Left out, there is no
    /// lower bound.
    double min() default -Double.MAX_VALUE;

    /// The largest value of an `int` or `double` field. Left out, there is no
    /// upper bound.
    double max() default Double.MAX_VALUE;

    /// The values a `String` field may take, shown in a picker.
    String[] choices() default {};

    /// True when a change takes effect only after a restart; the settings
    /// screen says so.
    boolean requiresRestart() default false;
}
