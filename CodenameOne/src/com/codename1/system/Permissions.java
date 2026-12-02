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
import com.codename1.bluetooth.Bluetooth;
import com.codename1.bluetooth.BluetoothPermission;
import com.codename1.notifications.NotificationPermissionCallback;
import com.codename1.notifications.NotificationPermissionResult;
import com.codename1.ui.Display;
import com.codename1.util.AsyncResource;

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
    private static CodenameOneImplementation implInstance;

    /// Invoked internally from Display, this method is for internal use only
    ///
    /// #### Parameters
    ///
    /// - `impl`: implementation instance
    public static void setImplementation(CodenameOneImplementation impl) {
        implInstance = impl;
    }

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
    /// Bluetooth is answered by
    /// `com.codename1.bluetooth.Bluetooth#hasPermission(BluetoothPermission)`,
    /// and the platform is asked only to tell a refusal from a question not
    /// asked yet. Contacts are not answered by
    /// `Display#isContactsPermissionGranted()` here: on iOS that call prompts.
    ///
    /// #### Parameters
    ///
    /// - `permission`: one of the permission names of this class
    ///
    /// #### Returns
    ///
    /// one of the status constants
    public static int check(String permission) {
        CodenameOneImplementation impl = implInstance;
        if (impl == null || permission == null) {
            return UNKNOWN;
        }
        if (BLUETOOTH.equals(permission) && bluetoothGranted()) {
            return GRANTED;
        }
        return impl.getFeaturePlatforms().getDeviceServices().checkPermission(permission);
    }

    private static boolean bluetoothGranted() {
        Bluetooth bt = Display.getInstance().getBluetooth();
        return bt != null && bt.isSupported() && bt.hasPermission(BluetoothPermission.SCAN)
                && bt.hasPermission(BluetoothPermission.CONNECT);
    }

    /// Asks the user for a permission when it is not granted yet, and blocks
    /// until they answer.
    ///
    /// Contacts go through `Display#isContactsPermissionGranted()`,
    /// notifications through `Display#requestNotificationPermission(NotificationPermissionCallback)`
    /// and Bluetooth through
    /// `com.codename1.bluetooth.Bluetooth#requestPermissions(BluetoothPermission...)`
    /// (scan and connect), so the prompt is the one those APIs show.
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
        CodenameOneImplementation impl = implInstance;
        if (impl == null || permission == null) {
            return UNKNOWN;
        }
        int current = check(permission);
        if (current == GRANTED) {
            return current;
        }
        if (CONTACTS.equals(permission) && Display.getInstance().isContactsPermissionGranted()) {
            return GRANTED;
        }
        if (NOTIFICATIONS.equals(permission)) {
            return requestNotifications();
        }
        if (BLUETOOTH.equals(permission)) {
            Bluetooth bt = Display.getInstance().getBluetooth();
            if (bt != null && bt.isSupported()) {
                Boolean ok = bt.requestPermissions(BluetoothPermission.SCAN, BluetoothPermission.CONNECT).get();
                return Boolean.TRUE.equals(ok) ? GRANTED : impl.getFeaturePlatforms().getDeviceServices().checkPermission(permission);
            }
        }
        return impl.getFeaturePlatforms().getDeviceServices().requestPermission(permission, reason);
    }

    private static int requestNotifications() {
        final AsyncResource<NotificationPermissionResult> answer = new AsyncResource<NotificationPermissionResult>();
        Display.getInstance().requestNotificationPermission(new NotificationPermissionCallback() {
            @Override
            public void notificationPermissionResult(NotificationPermissionResult result) {
                answer.complete(result);
            }
        });
        NotificationPermissionResult r = answer.get();
        if (r == null) {
            return UNKNOWN;
        }
        switch (r.getAuthorizationLevel()) {
            case AUTHORIZED:
                return GRANTED;
            case PROVISIONAL:
            case EPHEMERAL:
                return LIMITED;
            case NOT_DETERMINED:
                return NOT_DETERMINED;
            default:
                return DENIED;
        }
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
