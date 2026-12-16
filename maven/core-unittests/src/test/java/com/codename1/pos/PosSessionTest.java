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
package com.codename1.pos;

import com.codename1.junit.UITestBase;
import com.codename1.payment.terminal.CardReceipt;
import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.TerminalFactory;
import com.codename1.payment.terminal.TerminalOperation;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalRegistry;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.TerminalSettings;
import com.codename1.util.AsyncResource;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PosSessionTest extends UITestBase {

    static final class FixedTerminal extends PaymentTerminal {
        final TerminalResult result;

        FixedTerminal(TerminalResult result) {
            this.result = result;
        }

        @Override
        public boolean supports(TerminalOperation operation) {
            return operation == TerminalOperation.SALE;
        }

        @Override
        public AsyncResource<TerminalResult> collect(TerminalPaymentRequest request) {
            AsyncResource<TerminalResult> r = new AsyncResource<TerminalResult>();
            r.complete(result);
            return r;
        }

        @Override
        public void cancel() {
        }
    }

    static final class RecordingPrinter implements ReceiptPrinter, CashDrawer {
        final List<ReceiptDocument> printed = new ArrayList<ReceiptDocument>();
        int opened;

        @Override
        public AsyncResource<Boolean> print(ReceiptDocument receipt) {
            printed.add(receipt);
            AsyncResource<Boolean> r = new AsyncResource<Boolean>();
            r.complete(Boolean.TRUE);
            return r;
        }

        @Override
        public AsyncResource<Boolean> open() {
            opened++;
            AsyncResource<Boolean> r = new AsyncResource<Boolean>();
            r.complete(Boolean.TRUE);
            return r;
        }
    }

    static List<String> lines(ReceiptDocument r) {
        List<String> out = new ArrayList<String>();
        for (ReceiptDocument.Op op : r.getOps()) {
            if (op.getType() == ReceiptDocument.Op.LINE) {
                out.add(op.getText());
            }
        }
        return out;
    }

    @Test
    void registryCreatesByProviderId() {
        TerminalRegistry.register("fixed-test", new TerminalFactory() {
            @Override
            public PaymentTerminal create(TerminalSettings s) {
                return new FixedTerminal(new TerminalResult(TerminalResult.Status.DECLINED, s.require("id"), null));
            }
        });
        assertTrue(TerminalRegistry.getProviderIds().contains("fixed-test"));
        PaymentTerminal t = TerminalRegistry.create("fixed-test", new TerminalSettings().set("id", "x1"));
        assertEquals("x1", ((FixedTerminal) t).result.getTransactionId());
        assertThrows(IllegalArgumentException.class, () -> TerminalRegistry.create("fixed-test", new TerminalSettings()));
        assertThrows(IllegalArgumentException.class, () -> TerminalRegistry.create("nope", null));
    }

    @Test
    void builtInProvidersRegisterFromSettings() {
        com.codename1.payment.terminal.square.SquareTerminal.register();
        com.codename1.payment.terminal.zvt.ZvtTerminal.register();
        assertNotNull(TerminalRegistry.create("square", new TerminalSettings().set("deviceId", "d1")));
        assertNotNull(TerminalRegistry.create("zvt", new TerminalSettings().set("host", "127.0.0.1")));
        assertThrows(IllegalArgumentException.class, () -> TerminalRegistry.create("square", new TerminalSettings()));
    }

    @Test
    void settingsParse() {
        TerminalSettings s = new TerminalSettings().set("n", "42").set("b", "YES");
        assertEquals(42, s.getInt("n", 0));
        assertEquals(7, s.getInt("missing", 7));
        assertTrue(s.getBoolean("b", false));
        assertThrows(IllegalArgumentException.class, () -> new TerminalSettings().set("n", "x").getInt("n", 0));
    }

    @Test
    void approvedPaymentPrintsSaleThenCardSummary() {
        TerminalResult ok = new TerminalResult.Builder(TerminalResult.Status.APPROVED)
                .transactionId("tx9").amount(350, "EUR")
                .receipt(new CardReceipt().setBrand("VISA").setMaskedPan("****4242").setAuthorizationCode("A1"))
                .build();
        RecordingPrinter pr = new RecordingPrinter();
        PosSession pos = new PosSession(new FixedTerminal(ok)).setPrinter(pr);
        final TerminalResult[] got = new TerminalResult[1];
        pos.pay(new TerminalPaymentRequest(350, "EUR"), new ReceiptDocument().setWidth(20).line("Latte"))
                .ready(r -> got[0] = r);
        assertSame(ok, got[0]);
        assertEquals(1, pr.printed.size());
        List<String> l = lines(pr.printed.get(0));
        assertEquals("Latte", l.get(0));
        assertTrue(l.contains("VISA        ****4242"), l.toString());
        assertTrue(l.contains("Approved    3.50 EUR"), l.toString());
    }

    @Test
    void declinedPaymentPrintsNothing() {
        RecordingPrinter pr = new RecordingPrinter();
        PosSession pos = new PosSession(new FixedTerminal(
                new TerminalResult(TerminalResult.Status.DECLINED, null, "no"))).setPrinter(pr);
        pos.pay(new TerminalPaymentRequest(100, "EUR"), new ReceiptDocument().line("x"));
        assertTrue(pr.printed.isEmpty());
    }

    @Test
    void terminalReceiptLinesWinOverSummary() {
        TerminalResult ok = new TerminalResult.Builder(TerminalResult.Status.APPROVED).amount(100, "EUR")
                .receipt(new CardReceipt().setCustomerReceipt(new String[] {"CARD COPY"})
                        .setMerchantReceipt(new String[] {"MERCHANT COPY"}))
                .build();
        RecordingPrinter pr = new RecordingPrinter();
        new PosSession(new FixedTerminal(ok)).setPrinter(pr).setPrintMerchantCopy(true)
                .pay(new TerminalPaymentRequest(100, "EUR"), null);
        List<String> l = lines(pr.printed.get(0));
        assertTrue(l.contains("CARD COPY") && l.contains("MERCHANT COPY"), l.toString());
        assertFalse(l.contains("Approved    1.00 EUR"));
    }

    @Test
    void cashSaleOpensDrawerAndPrints() {
        RecordingPrinter pr = new RecordingPrinter();
        final Boolean[] done = new Boolean[1];
        new PosSession(null).setPrinter(pr).setDrawer(pr).cashSale(new ReceiptDocument().line("Cash")).ready(b -> done[0] = b);
        assertEquals(1, pr.opened);
        assertEquals(1, pr.printed.size());
        assertEquals(Boolean.TRUE, done[0]);
    }

    @Test
    void receiptColumnsFitWidth() {
        ReceiptDocument r = new ReceiptDocument().setWidth(12).columns("Cappuccino large", "4.50").rule();
        List<String> l = lines(r);
        assertEquals("Cappucc 4.50", l.get(0));
        assertEquals("------------", l.get(1));
    }

    @Test
    void escPosRendersReceipt() {
        EscPosPrinter p = new EscPosPrinter(com.codename1.io.link.MemoryLink.pair()[0]);
        p.render(new ReceiptDocument().bold(true).line("A").barcode("12"));
        byte[] job = p.getJob();
        byte[] tail = new byte[] {0x1d, 0x6b, 73, 4, '{', 'B', '1', '2'};
        byte[] end = new byte[tail.length];
        System.arraycopy(job, job.length - tail.length, end, 0, tail.length);
        assertArrayEquals(tail, end);
    }
}
