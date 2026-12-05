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
package com.codename1.desktop;

import com.codename1.impl.CodenameOneImplementation;
import com.codename1.notifications.LocalNotification;
import com.codename1.ui.Display;

/// Shows a native desktop notification now. It is a shortcut over
/// `LocalNotification`: the notification goes through the same port path,
/// and a click on it reaches the application's `LocalNotificationCallback`
/// with the identifier given here. Mobile platforms answer false from
/// `#isSupported()`; `LocalNotification` itself still works there.
///
/// ```java
/// if (DesktopNotifications.isSupported()) {
///     DesktopNotifications.show("build-done", "Build finished", "All tests passed");
/// }
/// ```
public final class DesktopNotifications {
    private static CodenameOneImplementation implInstance;

    /// Invoked internally from Display, this method is for internal use only
    ///
    /// #### Parameters
    ///
    /// - `impl`: implementation instance
    public static void setImplementation(CodenameOneImplementation impl) {
        implInstance = impl;
    }

    private DesktopNotifications() {
    }

    /// True when the platform shows native desktop notifications.
    ///
    /// #### Returns
    ///
    /// true on a desktop platform with notifications
    public static boolean isSupported() {
        CodenameOneImplementation impl = implInstance;
        return impl != null && impl.getFeaturePlatforms().getDesktopIntegration().isDesktopNotificationSupported();
    }

    /// Shows a notification now.
    ///
    /// #### Parameters
    ///
    /// - `id`: the identifier the click callback receives
    /// - `title`: the title
    /// - `body`: the body text
    ///
    /// #### Returns
    ///
    /// the notification that was scheduled, or null when not supported
    public static LocalNotification show(String id, String title, String body) {
        LocalNotification n = create(id, title, body);
        if (!isSupported()) {
            return null;
        }
        Display.getInstance().scheduleLocalNotification(n, System.currentTimeMillis() + 10,
                LocalNotification.REPEAT_NONE);
        return n;
    }

    /// Removes a notification shown by `#show(String, String, String)`.
    ///
    /// #### Parameters
    ///
    /// - `id`: its identifier
    public static void dismiss(String id) {
        if (isSupported()) {
            Display.getInstance().cancelLocalNotification(id);
        }
    }

    static LocalNotification create(String id, String title, String body) {
        if (id == null || id.length() == 0) {
            throw new IllegalArgumentException("id is required");
        }
        LocalNotification n = new LocalNotification();
        n.setId(id);
        n.setAlertTitle(title == null ? "" : title);
        n.setAlertBody(body == null ? "" : body);
        return n;
    }
}
