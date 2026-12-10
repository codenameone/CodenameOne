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

/// What a [PaymentTerminal] should charge.
///
/// The amount is in the currency's minor unit -- cents for USD, yen for JPY --
/// the way every payment provider takes it, so no floating point rounding
/// ever reaches a price.
///
/// ```java
/// TerminalPaymentRequest req = new TerminalPaymentRequest(1250, "USD")
///         .setReference("order-1042");
/// ```
public final class TerminalPaymentRequest {
    private final long amount;
    private final String currency;
    private String reference;
    private String providerReference;
    private boolean preAuthorization;
    private boolean askForTip;
    private long tipAmount;
    private long cashbackAmount;

    /// #### Parameters
    ///
    /// - `amount`: the amount in the currency's minor unit; must be positive
    ///
    /// - `currency`: the ISO 4217 code, such as `USD`
    public TerminalPaymentRequest(long amount, String currency) {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive: " + amount);
        }
        if (currency == null || currency.length() != 3) {
            throw new IllegalArgumentException("currency must be an ISO 4217 code: " + currency);
        }
        this.amount = amount;
        this.currency = currency;
    }

    /// The amount in the currency's minor unit.
    public long getAmount() {
        return amount;
    }

    /// The ISO 4217 currency code, as given.
    public String getCurrency() {
        return currency;
    }

    /// The app's own identifier for the sale, such as an order number.
    /// Sent to providers that record one, and what
    /// [PaymentTerminal#lookup(String)] finds the payment by; may be null,
    /// but a sale without one cannot be looked up after contact is lost.
    public String getReference() {
        return reference;
    }

    /// Sets [#getReference()].
    ///
    /// #### Returns
    ///
    /// this request
    public TerminalPaymentRequest setReference(String reference) {
        this.reference = reference;
        return this;
    }

    /// The provider-side payment this request completes, created by the
    /// app's server: a Stripe PaymentIntent's client secret for `TapToPay`,
    /// or its ID (`pi_...`) for `StripeReaderTerminal`. Most terminals need
    /// none.
    public String getProviderReference() {
        return providerReference;
    }

    /// Sets [#getProviderReference()].
    ///
    /// #### Returns
    ///
    /// this request
    public TerminalPaymentRequest setProviderReference(String providerReference) {
        this.providerReference = providerReference;
        return this;
    }

    /// True to reserve the amount rather than charge it; the money moves
    /// only on [PaymentTerminal#capture(String, long, String)]. Needs
    /// [TerminalOperation#PRE_AUTHORIZATION].
    public boolean isPreAuthorization() {
        return preAuthorization;
    }

    /// Sets [#isPreAuthorization()].
    ///
    /// #### Returns
    ///
    /// this request
    public TerminalPaymentRequest setPreAuthorization(boolean preAuthorization) {
        this.preAuthorization = preAuthorization;
        return this;
    }

    /// True to let the customer add a tip on the terminal before the card
    /// is read. The tip comes back as [TerminalResult#getTipAmount()]. Needs
    /// [TerminalOperation#TIPPING].
    public boolean isAskForTip() {
        return askForTip;
    }

    /// Sets [#isAskForTip()].
    ///
    /// #### Returns
    ///
    /// this request
    public TerminalPaymentRequest setAskForTip(boolean askForTip) {
        this.askForTip = askForTip;
        return this;
    }

    /// A tip the app already knows, in the minor unit, included in
    /// [#getAmount()] -- the terminal shows and reports it separately.
    /// Zero for none.
    public long getTipAmount() {
        return tipAmount;
    }

    /// Sets [#getTipAmount()].
    ///
    /// #### Returns
    ///
    /// this request
    public TerminalPaymentRequest setTipAmount(long tipAmount) {
        if (tipAmount < 0 || tipAmount > amount) {
            throw new IllegalArgumentException("tip must be between 0 and the amount: " + tipAmount);
        }
        this.tipAmount = tipAmount;
        return this;
    }

    /// Cash handed to the customer, in the minor unit, charged on top of
    /// [#getAmount()]. Zero for none. Needs [TerminalOperation#CASHBACK],
    /// and most acquirers allow it only for debit cards.
    public long getCashbackAmount() {
        return cashbackAmount;
    }

    /// Sets [#getCashbackAmount()].
    ///
    /// #### Returns
    ///
    /// this request
    public TerminalPaymentRequest setCashbackAmount(long cashbackAmount) {
        if (cashbackAmount < 0) {
            throw new IllegalArgumentException("cashback must not be negative: " + cashbackAmount);
        }
        this.cashbackAmount = cashbackAmount;
        return this;
    }
}
