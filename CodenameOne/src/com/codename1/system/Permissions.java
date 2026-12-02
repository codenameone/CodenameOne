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
package com.codename1.system;

import com.codename1.impl.CodenameOneImplementation;
import com.codename1.ui.Display;

/// Checks and requests runtime permissions in one place.
///
/// This class declares nothing. A permission reaches the Android manifest
/// or the iOS `Info.plist` only because the build detected a feature class
/// that needs it (the camera, location, contacts and so on). Asking for a
/// permission no feature declared answers `DENIED`, and the log names the
/// reason.
///
/// `#request(String, String)` blocks until the user answers, so call it
/// from the EDT (it uses `invokeAndBlock` where needed) or from a
/// background thread.
///
/// ```java
/// if (Permissions.check(Permissions.CAMERA) != Permissions.GRANTED) {
///     int status = Permissions.request(Permissions.CAMERA, "To scan receipts");
///     Log.p("Camera permission: " + status);
/// }
/// ```
public final class Permissions {
    /// The camera.
    public static final String CAMERA = "camera";
    /// The microphone.
    public static final String MICROPHONE = "microphone";
    /// Location while the application is in use.
    public static final String LOCATION = "location";
    /// Location in the background.
    public static final String LOCATION_ALWAYS = "locationAlways";
    /// The address book.
    public static final String CONTACTS = "contacts";
    /// The calendar.
    public static final String CALENDAR = "calendar";
    /// The photo library.
    public static final String PHOTOS = "photos";
    /// Posting notifications.
    public static final String NOTIFICATIONS = "notifications";
    /// Bluetooth devices.
    public static final String BLUETOOTH = "bluetooth";

    /// The platform cannot tell, or has no such permission.
    public static final int UNKNOWN = 0;
    /// The user has not been asked yet.
    public static final int NOT_DETERMINED = 1;
    /// The permission is granted.
    public static final int GRANTED = 2;
    /// The permission is denied, or was never declared.
    public static final int DENIED = 3;
    /// The user denied it and the platform no longer shows the prompt; only
    /// the system settings can grant it now.
    public static final int DENIED_PERMANENTLY = 4;
    /// Granted with restrictions, such as limited photo access or
    /// approximate location.
    public static final int LIMITED = 5;

    private Permissions() {
    }

    /// The current status of a permission. Never prompts.
    ///
    /// #### Parameters
    ///
    /// - `permission`: one of the permission names of this class
    ///
    /// #### Returns
    ///
    /// one of the status constants
    public static int check(String permission) {
        CodenameOneImplementation impl = Display.getPlatformImplementation();
        if (impl == null || permission == null) {
            return UNKNOWN;
        }
        return impl.checkPermission(permission);
    }

    /// Asks the user for a permission when it is not granted yet, and blocks
    /// until they answer.
    ///
    /// #### Parameters
    ///
    /// - `permission`: one of the permission names of this class
    /// - `reason`: the explanation shown where the platform asks for one
    ///
    /// #### Returns
    ///
    /// the status after the request
    public static int request(String permission, String reason) {
        CodenameOneImplementation impl = Display.getPlatformImplementation();
        if (impl == null || permission == null) {
            return UNKNOWN;
        }
        int current = impl.checkPermission(permission);
        if (current == GRANTED) {
            return current;
        }
        return impl.requestPermission(permission, reason);
    }

    /// True when the permission is granted, fully or limited.
    ///
    /// #### Parameters
    ///
    /// - `permission`: one of the permission names of this class
    ///
    /// #### Returns
    ///
    /// true when granted
    public static boolean isGranted(String permission) {
        int s = check(permission);
        return s == GRANTED || s == LIMITED;
    }
}
