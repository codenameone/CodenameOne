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
package com.codename1.impl.android.taptopay;

import android.content.Context;
import com.codename1.payment.terminal.spi.TapToPayBridge;
import com.codename1.payment.terminal.tap.TapToPayCallbacks;

/// Tap to Pay for a build that does not bundle the Stripe Terminal SDK.
///
/// This stub is what every generated project compiles. It names nothing
/// outside the platform and Codename One, so the port's sources build
/// whatever the builder decided about Stripe -- including a builder older
/// than the feature, which knows nothing about it. The port's own Maven build
/// compiles this class too (it is not excluded), and that compile is the
/// proof: no Stripe type can come back into `Ports/Android/src` without
/// failing it.
///
/// For an app that referenced `com.codename1.payment.terminal.tap`, the
/// builder copies the real implementation
/// (`Ports/Android/optional/taptopay/AndroidTapToPay.java`, shipped as a
/// resource of the port jar) over this file, in the same step that adds the
/// SDK to the Gradle project. Keep the public constructor in step with it:
/// `AndroidImplementation.getTapToPayBridge()` reaches both by name.
public class AndroidTapToPay implements TapToPayBridge {
    public AndroidTapToPay(Context context) {
    }

    @Override
    public boolean isDeviceSupported() {
        return false;
    }

    @Override
    public void collect(int requestId, String clientSecret, long amount, String currency,
            String locationId, String merchantDisplayName, boolean simulated) {
        // TapToPay checks isDeviceSupported() first, so this is only reached by
        // a caller that skipped it; answer rather than leave it waiting.
        TapToPayCallbacks.deliverResult(requestId, TapToPayCallbacks.STATUS_ERROR, null,
                "Tap to Pay is not included in this build");
    }

    @Override
    public void cancel(int requestId) {
    }

    @Override
    public void connectionTokenReady(int tokenRequestId, String token, String error) {
    }
}
