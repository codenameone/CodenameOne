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
package com.codename1.pos.spi;

import java.util.Map;

/// What a port offers the smart-POS classes: a built-in printer service, broadcast
/// scanners and launching another application for a result. Obtained from
/// `Display.getPosBridge()`, which answers `null` on platforms with none of this.
///
/// Callbacks may arrive on any thread; the core classes move them to the EDT.
public interface PosBridge {

    /// Answers whether the Sunmi printer service is installed on this device.
    ///
    /// #### Returns
    ///
    /// true when the service can be bound
    boolean isSunmiPrinterAvailable();

    /// Sends ESC/POS bytes to the Sunmi printer service.
    ///
    /// #### Parameters
    ///
    /// - `data`: the ESC/POS job
    ///
    /// - `callback`: told once whether the service accepted the job
    void sunmiPrintRaw(byte[] data, ResultCallback callback);

    /// Starts listening for a broadcast carrying scanned data.
    ///
    /// #### Parameters
    ///
    /// - `action`: the broadcast action
    ///
    /// - `extraKey`: the extra holding the scanned text
    ///
    /// - `callback`: called with every scan
    ///
    /// #### Returns
    ///
    /// a handle for [#unregisterBroadcast(Object)]
    Object registerBroadcast(String action, String extraKey, ScanCallback callback);

    /// Stops a listener started by [#registerBroadcast(String, String, ScanCallback)].
    ///
    /// #### Parameters
    ///
    /// - `handle`: the handle it returned
    void unregisterBroadcast(Object handle);

    /// Launches another application for a result.
    ///
    /// #### Parameters
    ///
    /// - `action`: the intent action
    ///
    /// - `packageName`: the application to target, or null for any that handles the action
    ///
    /// - `extras`: the extras; values are `String`, `Long` or `Integer`
    ///
    /// - `callback`: told when the activity started and when it returned
    void launchForResult(String action, String packageName, Map<String, Object> extras,
            IntentCallback callback);

    /// The outcome of a print job.
    interface ResultCallback {
        /// Reports the outcome.
        ///
        /// #### Parameters
        ///
        /// - `success`: true when the service accepted the job
        ///
        /// - `error`: why it did not, or null
        void onResult(boolean success, String error);
    }

    /// Receives scans.
    interface ScanCallback {
        /// Delivers one scan.
        ///
        /// #### Parameters
        ///
        /// - `data`: the scanned text
        void onScan(String data);
    }

    /// The life of a launched activity.
    interface IntentCallback {
        /// The activity was started, so the other application may now act on the request.
        void onStarted();

        /// The activity returned.
        ///
        /// #### Parameters
        ///
        /// - `resultCode`: the activity result code; -1 is OK, 0 is canceled
        ///
        /// - `extras`: the result's extras as text, never null
        void onResult(int resultCode, Map<String, String> extras);

        /// The activity could not be started.
        ///
        /// #### Parameters
        ///
        /// - `message`: why
        void onError(String message);
    }
}
