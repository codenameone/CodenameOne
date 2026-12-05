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

/// The outcome of one [PaymentTerminal#collect(TerminalPaymentRequest)].
///
/// Only [Status#APPROVED] means money moved. The transaction ID is the
/// provider's own -- a Stripe PaymentIntent ID, an Adyen PSP reference -- and
/// is what the app's server should look the payment up by before it fulfills
/// an order: a result on a device is a report, not proof.
public final class TerminalResult {
    /// How a payment ended.
    public enum Status {
        /// The card was charged (or authorized, for a manual-capture
        /// payment).
        APPROVED,
        /// The card or its issuer refused the payment.
        DECLINED,
        /// The customer or the app abandoned the payment.
        CANCELED,
        /// The terminal reported an error that is neither a decline nor a
        /// cancel, such as a timeout reading the card.
        FAILED
    }

    private final Status status;
    private final String transactionId;
    private final String message;

    /// #### Parameters
    ///
    /// - `status`: how the payment ended; never null
    ///
    /// - `transactionId`: the provider's ID for the payment, or null
    ///
    /// - `message`: the provider's explanation, or null
    public TerminalResult(Status status, String transactionId, String message) {
        if (status == null) {
            throw new IllegalArgumentException("status");
        }
        this.status = status;
        this.transactionId = transactionId;
        this.message = message;
    }

    /// How the payment ended.
    public Status getStatus() {
        return status;
    }

    /// True for [Status#APPROVED].
    public boolean isApproved() {
        return status == Status.APPROVED;
    }

    /// The provider's identifier for the payment, or null when the provider
    /// gave none.
    public String getTransactionId() {
        return transactionId;
    }

    /// The provider's explanation (a decline code, an error message), or
    /// null.
    public String getMessage() {
        return message;
    }

    @Override
    public String toString() {
        return "TerminalResult[" + status + ", " + transactionId + ", " + message + "]";
    }
}
