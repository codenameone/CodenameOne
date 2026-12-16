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

import com.codename1.io.Log;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.intent.IntentPaymentTerminal;
import com.codename1.pos.DataWedgeScanner;
import com.codename1.pos.PosSession;
import com.codename1.pos.SunmiPrinter;
import com.codename1.pos.SunmiScanner;

class CardTerminalsJava011Snippet {
    void sample() {
        // tag::card-terminals-java-011[]
        // The acquirer's payment app on the same device takes the card
        IntentPaymentTerminal terminal = new IntentPaymentTerminal(
                "com.example.acquirer.PAY", "com.example.acquirer");
        terminal.setAmountKey("amount");
        terminal.setCurrencyKey("currency");
        terminal.setResultKey("status");
        terminal.setApprovedValues("APPROVED");
        terminal.setDeclinedValues("DECLINED");
        terminal.setTransactionIdKey("transactionId");

        PosSession pos = new PosSession(terminal);
        SunmiPrinter printer = new SunmiPrinter();
        if (printer.isSupported()) {
            pos.setPrinter(printer);
            pos.setScanner(new SunmiScanner());
        } else {
            pos.setScanner(new DataWedgeScanner());
        }
        pos.startScanning(code -> Log.p("Scanned " + code));
        terminal.collect(new TerminalPaymentRequest(1250, "EUR"))
                .ready(result -> Log.p("Approved: " + result.isApproved()));
        // end::card-terminals-java-011[]
    }
}
