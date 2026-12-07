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
import com.codename1.io.link.TcpLink;
import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalRegistry;
import com.codename1.payment.terminal.TerminalSettings;
import com.codename1.payment.terminal.sumup.SumUpTerminal;
import com.codename1.payment.terminal.zvt.ZvtTerminal;
import com.codename1.pos.EscPosPrinter;
import com.codename1.pos.PosSession;
import com.codename1.pos.ReceiptDocument;

class CardTerminalsJava009Snippet {
    void sample() {
        // tag::card-terminals-java-009[]
        SumUpTerminal.register();
        ZvtTerminal.register();

        // The provider and its settings come from the shop's configuration
        TerminalSettings settings = new TerminalSettings()
                .set("readerId", "rdr_1JHCVHG5QJ8T0R4Q1FMA7ZKH0Y")
                .set("merchantCode", "MH4H92C7");
        PaymentTerminal terminal = TerminalRegistry.create("sumup", settings);

        EscPosPrinter printer = new EscPosPrinter(new TcpLink("192.168.1.60", 9100));
        PosSession pos = new PosSession(terminal)
                .setPrinter(printer)
                .setDrawer(printer)
                .setDeviceErrorHandler(err -> Log.p("Device: " + err.getMessage()));

        ReceiptDocument sale = new ReceiptDocument()
                .align(ReceiptDocument.CENTER).bold(true).line("CAFE").bold(false)
                .align(ReceiptDocument.LEFT)
                .columns("Latte", "3.50")
                .columns("Croissant", "2.20")
                .rule()
                .columns("Total", "5.70 EUR");
        pos.pay(new TerminalPaymentRequest(570, "EUR"), sale)
                .ready(result -> Log.p("Paid: " + result.isApproved()))
                .except(err -> Log.p("Payment: " + err.getMessage()));
        // end::card-terminals-java-009[]
    }
}
