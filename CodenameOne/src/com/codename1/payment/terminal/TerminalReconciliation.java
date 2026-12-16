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

/// The outcome of [PaymentTerminal#reconcile()]: the terminal closed its
/// batch and sent it to the acquirer for settlement.
///
/// The figures are the terminal's own. A provider that settles on its
/// servers reports what it knows; compare them with the app's records and
/// treat the acquirer's settlement report as authoritative.
public final class TerminalReconciliation {
    private final boolean success;
    private final int transactionCount;
    private final long totalAmount;
    private final String currency;
    private final String message;
    private final String[] receipt;

    /// #### Parameters
    ///
    /// - `success`: whether the terminal closed the batch
    ///
    /// - `transactionCount`: the number of payments in it, or -1 when the
    ///   terminal did not report it
    ///
    /// - `totalAmount`: their sum in the currency's minor unit, or -1 when
    ///   not reported
    ///
    /// - `currency`: the ISO 4217 code of the total, or null
    ///
    /// - `message`: the terminal's explanation, or null
    ///
    /// - `receipt`: the report as the terminal printed it, or null
    public TerminalReconciliation(boolean success, int transactionCount, long totalAmount,
            String currency, String message, String[] receipt) {
        this.success = success;
        this.transactionCount = transactionCount;
        this.totalAmount = totalAmount;
        this.currency = currency;
        this.message = message;
        if (receipt == null) {
            this.receipt = null;
        } else {
            this.receipt = new String[receipt.length];
            System.arraycopy(receipt, 0, this.receipt, 0, receipt.length);
        }
    }

    /// Whether the terminal closed the batch.
    public boolean isSuccess() {
        return success;
    }

    /// The number of payments in the batch, or -1 when not reported.
    public int getTransactionCount() {
        return transactionCount;
    }

    /// Their sum in the currency's minor unit, or -1 when not reported.
    public long getTotalAmount() {
        return totalAmount;
    }

    /// The ISO 4217 code of the total, or null.
    public String getCurrency() {
        return currency;
    }

    /// The terminal's explanation, or null.
    public String getMessage() {
        return message;
    }

    /// The report as the terminal printed it, line by line, or null.
    public String[] getReceipt() {
        if (receipt == null) {
            return null;
        }
        String[] out = new String[receipt.length];
        System.arraycopy(receipt, 0, out, 0, receipt.length);
        return out;
    }
}
