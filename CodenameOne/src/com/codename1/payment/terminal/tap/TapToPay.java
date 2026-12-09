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
package com.codename1.payment.terminal.tap;

import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.TerminalOperation;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.spi.TapToPayBridge;
import com.codename1.ui.Display;
import com.codename1.util.AsyncResource;

/// Takes contactless card payments with the phone itself: Tap to Pay on
/// iPhone and Tap to Pay on Android, over the Stripe Terminal SDK.
///
/// The customer holds their card or wallet to the back of the phone; there
/// is no reader hardware. Neither OS lets an app read a payment card
/// directly, so this always goes through Stripe, whose SDK carries the
/// certified card-reading component and returns only the outcome.
///
/// #### What your server does
///
/// 1. Issues connection tokens (`POST /v1/terminal/connection_tokens`),
///    which the app fetches through a [ConnectionTokenProvider].
/// 2. Creates a PaymentIntent for each sale with
///    `payment_method_types[]=card_present` and hands its client secret to
///    the app as the request's [TerminalPaymentRequest#getProviderReference()].
/// 3. Confirms the PaymentIntent succeeded before fulfilling the order.
///
/// ```java
/// // From your server; placeholders here.
/// String clientSecretFromServer = "pi_123_secret_456";
/// ConnectionTokenProvider tokens = () -> {
///     AsyncResource<String> token = new AsyncResource<>();
///     token.complete("pst_test_connection_token");
///     return token;
/// };
/// if (TapToPay.isSupported()) {
///     TapToPay tap = new TapToPay(tokens, "tml_FDOtHwxAAdIJOh");
///     tap.setMerchantDisplayName("Corner Bakery");
///     TerminalPaymentRequest req = new TerminalPaymentRequest(450, "USD")
///             .setProviderReference(clientSecretFromServer);
///     tap.collect(req).ready(result -> {
///         if (result.isApproved()) {
///             // tell the server to verify result.getTransactionId()
///         }
///     });
/// }
/// ```
///
/// #### Platform requirements
///
/// - **iOS**: iPhone XS or newer on iOS 16.4 or later, and the Tap to Pay on
///   iPhone entitlement, which Apple grants on request to apps of supported
///   payment providers. The build adds the entitlement to the app; the
///   provisioning profile must carry it too.
/// - **Android**: Android 8 (API 26) or later with NFC, not rooted, with
///   Google Play services. Builds that use this package get a minimum SDK
///   of 26.
/// - **Simulator**: a simulated phone that asks your token provider for a
///   token, then approves. An amount ending in `01` (such as 1001) is
///   declined, and one ending in `02` fails, so both paths can be tried.
///
/// Referencing this package is what adds the Stripe Terminal SDK to an
/// Android or iOS build; an app that does not use it carries none of it.
public final class TapToPay extends PaymentTerminal {
    private final ConnectionTokenProvider tokens;
    private final String locationId;
    private String merchantDisplayName;
    private boolean simulated;
    private int currentRequest = -1;

    /// #### Parameters
    ///
    /// - `tokens`: fetches connection tokens from your server
    ///
    /// - `locationId`: the Stripe location (`tml_...`) the phone takes
    ///   payments for
    public TapToPay(ConnectionTokenProvider tokens, String locationId) {
        if (tokens == null) {
            throw new IllegalArgumentException("tokens");
        }
        if (locationId == null || locationId.length() == 0) {
            throw new IllegalArgumentException("locationId");
        }
        this.tokens = tokens;
        this.locationId = locationId;
    }

    /// True when this device can take Tap to Pay payments: the build
    /// includes the SDK and the hardware and OS are supported. False in an
    /// app whose build was not given the SDK, and on platforms with none
    /// (desktop, web).
    ///
    /// #### Returns
    ///
    /// whether [#collect(TerminalPaymentRequest)] can run here
    public static boolean isSupported() {
        TapToPayBridge bridge = Display.getInstance().getTapToPayBridge();
        return bridge != null && bridge.isDeviceSupported();
    }

    /// The name shown on the payment sheet. Defaults to the name on the
    /// Stripe account.
    ///
    /// #### Parameters
    ///
    /// - `merchantDisplayName`: the name, or null for the default
    public void setMerchantDisplayName(String merchantDisplayName) {
        this.merchantDisplayName = merchantDisplayName;
    }

    /// Uses Stripe's simulated reader instead of the phone's NFC, so a test
    /// mode integration can run end to end on any device. Requires a test
    /// mode PaymentIntent.
    ///
    /// #### Parameters
    ///
    /// - `simulated`: true for the simulated reader
    public void setSimulated(boolean simulated) {
        this.simulated = simulated;
    }

    /// Takes a payment. The request needs the PaymentIntent's client secret
    /// as its [TerminalPaymentRequest#getProviderReference()].
    ///
    /// The first payment also connects the phone as a reader, which can
    /// download its configuration and take a while; on iOS the merchant is
    /// asked to accept Apple's terms the first time.
    ///
    /// #### Parameters
    ///
    /// - `request`: what to charge
    ///
    /// #### Returns
    ///
    /// the outcome, delivered on the EDT
    /// Sales only. A pre-authorization,
    /// capture, refund or reversal is decided by the PaymentIntent your
    /// server creates (`capture_method=manual`) and carried out with its
    /// secret key, so the app never asks for one here.
    @Override
    public boolean supports(TerminalOperation operation) {
        return operation == TerminalOperation.SALE;
    }

    @Override
    public AsyncResource<TerminalResult> collect(TerminalPaymentRequest request) {
        TerminalOperation missing = missingCapability(request);
        if (missing != null) {
            return unsupported(missing);
        }
        AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        TapToPayBridge bridge = Display.getInstance().getTapToPayBridge();
        if (bridge == null || !bridge.isDeviceSupported()) {
            out.error(new IllegalStateException("Tap to Pay is not supported on this device"));
            return out;
        }
        String secret = request.getProviderReference();
        if (secret == null || secret.length() == 0) {
            out.error(new IllegalArgumentException(
                    "Tap to Pay needs the PaymentIntent client secret as the provider reference"));
            return out;
        }
        if (currentRequest >= 0 || TapToPayCallbacks.hasPending()) {
            out.error(new IllegalStateException("A Tap to Pay payment is already in progress"));
            return out;
        }
        int id = TapToPayCallbacks.register(this, out, request.getReference());
        currentRequest = id;
        bridge.collect(id, secret, request.getAmount(), request.getCurrency(),
                locationId, merchantDisplayName, simulated);
        return out;
    }

    @Override
    public void cancel() {
        if (currentRequest < 0) {
            return;
        }
        TapToPayBridge bridge = Display.getInstance().getTapToPayBridge();
        if (bridge != null) {
            bridge.cancel(currentRequest);
        }
    }

    ConnectionTokenProvider getTokens() {
        return tokens;
    }

    void requestFinished(int id) {
        if (currentRequest == id) {
            currentRequest = -1;
        }
    }
}
