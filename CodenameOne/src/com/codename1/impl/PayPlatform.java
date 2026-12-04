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
package com.codename1.impl;

import com.codename1.util.SuccessCallback;

/// Apple Pay behind `com.codename1.payment.PlatformPay`.
///
/// A port returns its own subclass from the matching `create...Platform()`
/// method of `CodenameOneImplementation`; every default here answers "not
/// supported" so a port that does not override them degrades gracefully.
public class PayPlatform {
    // ---- com.codename1.payment.PlatformPay: Apple Pay through the port. The
    // Google Pay side is a PlatformPay.Provider the Android build installs.
    public boolean isPlatformPaySupported() {
        return false;
    }

    public void isPlatformPayReady(String merchantId, String networks, SuccessCallback<Boolean> callback) {
        callback.onSucess(Boolean.FALSE);
    }

    /// Shows the platform payment sheet. The callback receives `ok:` and the
    /// token, `cancel`, or `error:` and a message.
    ///
    /// #### Parameters
    ///
    /// - `merchantId`: the Apple Pay merchant id
    ///
    /// - `countryCode`: the merchant country
    ///
    /// - `currencyCode`: the currency
    ///
    /// - `label`: the summary line
    ///
    /// - `amount`: the decimal total
    ///
    /// - `networks`: comma separated card networks
    ///
    /// - `callback`: receives the encoded result
    public void requestPlatformPayment(String merchantId, String countryCode, String currencyCode,
            String label, String amount, String networks, SuccessCallback<String> callback) {
        callback.onSucess("error:Platform payments are not supported here");
    }

    /// Closes the payment sheet of the last successful
    /// `#requestPlatformPayment` with the outcome of the charge. A port whose
    /// sheet closes on its own does nothing.
    ///
    /// #### Parameters
    ///
    /// - `success`: true when the app's server charged the token
    public void completePlatformPayment(boolean success) {
    }
}
