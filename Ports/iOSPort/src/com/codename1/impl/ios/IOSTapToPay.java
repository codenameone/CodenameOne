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
package com.codename1.impl.ios;

import com.codename1.payment.terminal.spi.TapToPayBridge;

/// The iOS [TapToPayBridge], over StripeTerminal; the natives are in
/// `CN1TapToPay.m`. They are declared here rather than on [IOSNative], which
/// is past the size SpotBugs analyses (see `IOSFeatureNative`).
///
/// Answers come back through the static
/// `com.codename1.payment.terminal.tap.TapToPayCallbacks` methods, which
/// move to the EDT themselves.
class IOSTapToPay implements TapToPayBridge {
    /// True when this build compiled the natives in (`CN1_INCLUDE_TAP_TO_PAY`).
    native boolean isTapToPayCompiled();

    native boolean isTapToPayDeviceSupported();

    native void tapToPayCollect(int requestId, String clientSecret, long amount, String currency,
            String locationId, String merchantDisplayName, boolean simulated);

    native void tapToPayCancel(int requestId);

    native void tapToPayTokenReady(int tokenRequestId, String token, String error);

    @Override
    public boolean isDeviceSupported() {
        return isTapToPayDeviceSupported();
    }

    @Override
    public void collect(int requestId, String clientSecret, long amount, String currency,
            String locationId, String merchantDisplayName, boolean simulated) {
        tapToPayCollect(requestId, clientSecret, amount, currency, locationId,
                merchantDisplayName, simulated);
    }

    @Override
    public void cancel(int requestId) {
        tapToPayCancel(requestId);
    }

    @Override
    public void connectionTokenReady(int tokenRequestId, String token, String error) {
        tapToPayTokenReady(tokenRequestId, token, error);
    }
}
