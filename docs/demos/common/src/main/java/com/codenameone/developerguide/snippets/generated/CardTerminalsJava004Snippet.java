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
package com.codenameone.developerguide.snippets.generated;

import com.codename1.io.Log;
import com.codename1.payment.terminal.*;
import com.codename1.payment.terminal.square.*;

class CardTerminalsJava004Snippet {
    void sample() {
        // tag::card-terminals-java-004[]
        PaymentTerminal terminal = new SquareTerminal("device-id", null);
        TerminalPaymentRequest hold = new TerminalPaymentRequest(5000, "USD")
                .setReference("table-7")
                .setPreAuthorization(true);
        terminal.collect(hold).ready(auth -> {
            if (!auth.isApproved()) {
                return;
            }
            String id = auth.getTransactionId();
            // later, for the final amount including the tip
            terminal.capture(id, 5750, "USD").ready(done -> Log.p("Captured " + done.getStatus()));
        }).except(err -> {
            if (err instanceof TerminalOutcomeUnknownException) {
                // the card may have been charged: look it up before charging again
                terminal.lookup("table-7").ready(found -> Log.p("It was " + found.getStatus()));
            }
        });

        if (terminal.supports(TerminalOperation.REFUND)) {
            terminal.refund(new TerminalRefundRequest(1250, "USD").setOriginalTransactionId("pi_123"));
        }
        // end::card-terminals-java-004[]
    }
}
