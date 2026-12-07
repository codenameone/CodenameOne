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
package com.codename1.pos;

import com.codename1.pos.spi.PosBridge;
import com.codename1.ui.CN;
import com.codename1.util.SuccessCallback;

/// A scanner that delivers its reads as Android broadcasts: the common base of
/// [SunmiScanner] and [DataWedgeScanner]. Scans are delivered on the EDT. Where the
/// platform has no broadcasts [#isSupported()] is false and [#start(SuccessCallback)]
/// does nothing.
public class BroadcastScanner implements BarcodeScanner {
    private final PosBridge bridge;
    private final String action;
    private final String extraKey;
    private Object handle;

    /// #### Parameters
    ///
    /// - `bridge`: the platform bridge, or null for none
    ///
    /// - `action`: the broadcast action carrying a scan
    ///
    /// - `extraKey`: the extra holding the scanned text
    public BroadcastScanner(PosBridge bridge, String action, String extraKey) {
        this.bridge = bridge;
        this.action = action;
        this.extraKey = extraKey;
    }

    /// Answers whether the platform can receive scanner broadcasts.
    ///
    /// #### Returns
    ///
    /// true on Android
    public boolean isSupported() {
        return bridge != null;
    }

    /// The broadcast action listened for.
    ///
    /// #### Returns
    ///
    /// the action
    public String getAction() {
        return action;
    }

    /// The extra read from each broadcast.
    ///
    /// #### Returns
    ///
    /// the extra's key
    public String getExtraKey() {
        return extraKey;
    }

    /// Starts listening; a second call replaces the first callback.
    ///
    /// #### Parameters
    ///
    /// - `onScan`: called on the EDT with each scan
    @Override
    public void start(SuccessCallback<String> onScan) {
        if (bridge == null) {
            return;
        }
        stop();
        handle = bridge.registerBroadcast(action, extraKey, new Relay(onScan));
    }

    /// Stops listening.
    @Override
    public void stop() {
        if (handle != null && bridge != null) {
            bridge.unregisterBroadcast(handle);
        }
        handle = null;
    }

    private static final class Relay implements PosBridge.ScanCallback {
        private final SuccessCallback<String> onScan;

        Relay(SuccessCallback<String> onScan) {
            this.onScan = onScan;
        }

        @Override
        public void onScan(String data) {
            CN.callSerially(new Deliver(onScan, data));
        }
    }

    private static final class Deliver implements Runnable {
        private final SuccessCallback<String> onScan;
        private final String data;

        Deliver(SuccessCallback<String> onScan, String data) {
            this.onScan = onScan;
            this.data = data;
        }

        @Override
        public void run() {
            onScan.onSucess(data);
        }
    }
}
