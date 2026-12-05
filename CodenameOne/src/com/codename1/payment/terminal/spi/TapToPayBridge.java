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
package com.codename1.payment.terminal.spi;

/// What a port implements to read a card with the phone itself. Not for
/// applications, which use `com.codename1.payment.terminal.tap.TapToPay`.
///
/// Ports answer every request through
/// `com.codename1.payment.terminal.tap.TapToPayCallbacks`, from any thread;
/// the callbacks move to the EDT themselves.
public interface TapToPayBridge {
    /// True when this device can read a card at all (the right hardware and
    /// OS version, NFC present). Answers quickly, with no network.
    ///
    /// #### Returns
    ///
    /// whether Tap to Pay can run here
    boolean isDeviceSupported();

    /// Takes one payment: set up the SDK if needed, connect the phone as a
    /// reader at `locationId`, retrieve the PaymentIntent and collect and
    /// confirm it. Answered by `TapToPayCallbacks.deliverResult`.
    ///
    /// #### Parameters
    ///
    /// - `requestId`: echoed back with the outcome
    ///
    /// - `clientSecret`: the PaymentIntent's client secret
    ///
    /// - `amount`: the amount in minor units, as the app asked; the
    ///   PaymentIntent is authoritative, this is for simulators and logs
    ///
    /// - `currency`: the ISO 4217 code, as the app asked
    ///
    /// - `locationId`: the Stripe location the phone acts as a reader for
    ///
    /// - `merchantDisplayName`: the name on the payment sheet, or null
    ///
    /// - `simulated`: connect Stripe's simulated reader instead of the phone
    void collect(int requestId, String clientSecret, long amount, String currency,
            String locationId, String merchantDisplayName, boolean simulated);

    /// Cancels the collection `requestId` if it is still waiting for a card.
    ///
    /// #### Parameters
    ///
    /// - `requestId`: the request to cancel
    void cancel(int requestId);

    /// Answers a `TapToPayCallbacks.fetchConnectionToken` request.
    ///
    /// #### Parameters
    ///
    /// - `tokenRequestId`: the ID the port asked with
    ///
    /// - `token`: the token, or null when `error` is set
    ///
    /// - `error`: why no token could be had, or null
    void connectionTokenReady(int tokenRequestId, String token, String error);
}
