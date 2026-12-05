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
package com.codename1.payment.terminal;

import com.codename1.util.AsyncResource;

/// A card terminal that takes one in-person payment at a time.
///
/// Every implementation answers the same way: [#collect(TerminalPaymentRequest)]
/// returns a resource that completes with a [TerminalResult] once the card
/// was approved, declined or the payment canceled. It completes with an
/// error only when the terminal could not be asked at all -- no network, a
/// rejected credential, a malformed answer -- so a decline is never an
/// exception.
///
/// The implementations in this tree:
///
/// - `com.codename1.payment.terminal.tap.TapToPay` -- the phone itself reads
///   the card (Tap to Pay on iPhone and Android, over the Stripe Terminal SDK).
/// - `com.codename1.payment.terminal.stripe.StripeReaderTerminal` -- a Stripe
///   smart reader on the counter, driven over Stripe's API. Works from every
///   platform, the desktop ones included.
/// - `com.codename1.payment.terminal.adyen.AdyenCloudTerminal` -- any Adyen
///   terminal, through Adyen's cloud Terminal API. Every platform as well.
public interface PaymentTerminal {
    /// Starts a payment.
    ///
    /// Only one payment can be in progress per terminal; a second call while
    /// one is running completes with an error and leaves the first alone.
    ///
    /// #### Parameters
    ///
    /// - `request`: what to charge
    ///
    /// #### Returns
    ///
    /// the outcome, delivered on the EDT
    AsyncResource<TerminalResult> collect(TerminalPaymentRequest request);

    /// Asks the terminal to abandon the payment in progress.
    ///
    /// Best effort: a card that was already read may still be approved, so
    /// the payment's outcome is whatever [#collect(TerminalPaymentRequest)]
    /// delivers, [TerminalResult.Status#CANCELED] when the cancel won. Does
    /// nothing when no payment is in progress.
    void cancel();
}
