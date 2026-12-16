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
package com.codename1.payment.terminal.helcim;

import com.codename1.junit.UITestBase;
import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.ScriptedTransport;
import com.codename1.payment.terminal.TerminalOperation;
import com.codename1.payment.terminal.TerminalOutcomeUnknownException;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalRefundRequest;
import com.codename1.payment.terminal.TerminalRegistry;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.TerminalSettings;
import com.codename1.util.AsyncResource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HelcimTerminalTest extends UITestBase {
    private static String tx(String status) {
        return "{\"transactionId\":25764674,\"status\":\"" + status + "\",\"type\":\"purchase\","
                + "\"amount\":10.99,\"currency\":\"CAD\",\"invoiceNumber\":\"INV-1\",\"cardType\":\"VI\","
                + "\"cardNumber\":\"4242424242\",\"approvalCode\":\"T3E5ST\"}";
    }

    private static HelcimTerminal immediate(ScriptedTransport t) {
        HelcimTerminal term = new HelcimTerminal("DY6L", "test_token") {
            @Override
            protected void schedule(int delay, Runnable task) {
                task.run();
            }
        };
        term.setTransport(t);
        return term;
    }

    private static HelcimTerminal waiting(ScriptedTransport t) {
        HelcimTerminal term = new HelcimTerminal("DY6L", null) {
            @Override
            protected void schedule(int delay, Runnable task) {
                // never polls
            }
        };
        term.setTransport(t);
        return term;
    }

    private static TerminalResult await(AsyncResource<TerminalResult> r) {
        assertTrue(r.isDone(), "answered");
        return r.get();
    }

    private static Throwable failure(AsyncResource<?> r) {
        assertTrue(r.isDone(), "answered");
        Throwable[] seen = new Throwable[1];
        r.except(e -> seen[0] = e);
        assertNotNull(seen[0], "failed");
        return seen[0];
    }

    @Test
    void saleIsPolledByInvoiceToApproved() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(202, "")
                .answer(200, "[]")
                .answer(200, "[" + tx("APPROVED") + "]");
        TerminalResult r = await(immediate(t).collect(new TerminalPaymentRequest(1099, "CAD")
                .setReference("INV-1")));
        assertTrue(r.isApproved());
        assertEquals("25764674", r.getTransactionId());
        assertEquals(1099, r.getApprovedAmount());
        assertEquals("424242******4242", r.getReceipt().getMaskedPan());
        assertEquals("T3E5ST", r.getReceipt().getAuthorizationCode());
        assertTrue(t.sent.get(0).url.endsWith("/v2/devices/DY6L/payment/purchase"));
        String body = t.sent.get(0).body;
        assertTrue(body.contains("\"transactionAmount\":10.99") && body.contains("\"invoiceNumber\":\"INV-1\""),
                body);
        assertEquals("test_token", t.sent.get(0).headers.get("api-token"));
        assertTrue(t.sent.get(2).url.endsWith("/v2/card-transactions?invoiceNumber=INV-1"));
    }

    @Test
    void declinedThroughTheWebhook() {
        ScriptedTransport t = new ScriptedTransport().answer(202, "").answer(200, tx("DECLINED"));
        HelcimTerminal term = waiting(t);
        term.setDeclineGrace(0);
        AsyncResource<TerminalResult> r = term.collect(new TerminalPaymentRequest(1099, "CAD").setReference("INV-1"));
        assertFalse(r.isDone());
        term.onWebhook("{\"id\":\"25764674\",\"type\":\"cardTransaction\"}");
        assertEquals(TerminalResult.Status.DECLINED, await(r).getStatus());
        assertTrue(t.sent.get(1).url.endsWith("/v2/card-transactions/25764674"));
        assertNull(t.sent.get(0).headers.get("api-token"));
    }

    @Test
    void cancelOnTheDeviceArrivesByWebhook() {
        ScriptedTransport t = new ScriptedTransport().answer(202, "");
        HelcimTerminal term = waiting(t);
        AsyncResource<TerminalResult> r = term.collect(new TerminalPaymentRequest(100, "CAD").setReference("INV-1"));
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "CAD"))) instanceof IllegalStateException);
        term.cancel();
        assertEquals(1, t.sent.size(), "no cancel request is documented");
        term.onWebhook("{\"type\":\"terminalCancel\",\"data\":{\"deviceCode\":\"OTHR\",\"invoiceNumber\":\"\"}}");
        assertFalse(r.isDone(), "another device's cancel");
        term.onWebhook("{\"type\":\"terminalCancel\",\"data\":{\"deviceCode\":\"DY6L\",\"invoiceNumber\":\"INV-1\"}}");
        assertEquals(TerminalResult.Status.CANCELED, await(r).getStatus());
    }

    @Test
    void aDeviceThatIsNotListeningIsAPlainError() {
        ScriptedTransport t = new ScriptedTransport().answer(409, "{\"errors\":\"Device Not Listening\"}");
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "CAD")));
        assertFalse(e instanceof TerminalOutcomeUnknownException);
        assertEquals("Device Not Listening", e.getMessage());
    }

    @Test
    void aLostOrFailedPurchaseIsUnknownAndNeverRetried() {
        ScriptedTransport t = new ScriptedTransport().drop().answer(500, "{}");
        HelcimTerminal term = immediate(t);
        Throwable e = failure(term.collect(new TerminalPaymentRequest(100, "CAD").setReference("INV-9")));
        assertTrue(e instanceof TerminalOutcomeUnknownException);
        assertEquals("INV-9", ((TerminalOutcomeUnknownException) e).getTransactionId());
        assertEquals(1, t.sent.size());
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "CAD")))
                instanceof TerminalOutcomeUnknownException);
    }

    @Test
    void anAcceptedSaleWithNoResultIsUnknown() {
        ScriptedTransport t = new ScriptedTransport().answer(202, "");
        HelcimTerminal term = immediate(t);
        term.setMaxWait(-1);
        Throwable e = failure(term.collect(new TerminalPaymentRequest(100, "CAD").setReference("INV-3")));
        assertTrue(e instanceof TerminalOutcomeUnknownException);
        assertEquals("INV-3", ((TerminalOutcomeUnknownException) e).getTransactionId());
    }

    @Test
    void lookupPingAndUnsupported() {
        ScriptedTransport t = new ScriptedTransport().answer(200, tx("APPROVED")).answer(200, "{}");
        HelcimTerminal term = immediate(t);
        assertTrue(await(term.lookup("25764674")).isApproved());
        AsyncResource<Boolean> ping = term.ping();
        assertTrue(ping.isDone() && ping.get());
        assertTrue(t.sent.get(1).url.endsWith("/v2/devices/DY6L/ping"));
        assertFalse(term.supports(TerminalOperation.REFUND));
        assertTrue(failure(term.refund(new TerminalRefundRequest(1, "CAD").setOriginalTransactionId("1")))
                instanceof UnsupportedOperationException);
        assertTrue(failure(term.collect(new TerminalPaymentRequest(1, "CAD").setPreAuthorization(true)))
                instanceof UnsupportedOperationException);
    }

    @Test
    void approvedWinsOverAnEarlierDecline() {
        String list = "[" + tx("DECLINED") + "," + tx("APPROVED") + "]";
        assertEquals("APPROVED", HelcimTerminal.pickTransaction(HelcimTerminal.parseAny(list), "INV-1")
                .get("status"));
        assertEquals("10.99", HelcimTerminal.decimal(1099));
    }

    @Test
    void factoryFromSettings() {
        HelcimTerminal.register();
        PaymentTerminal p = TerminalRegistry.create("helcim", new TerminalSettings().set("deviceCode", "DY6L")
                .set("apiBase", "https://pos.example.com/helcim"));
        assertTrue(p instanceof HelcimTerminal);
        ScriptedTransport t = new ScriptedTransport().answer(200, tx("APPROVED"));
        ((HelcimTerminal) p).setTransport(t);
        p.lookup("7");
        assertEquals("https://pos.example.com/helcim/v2/card-transactions/7", t.sent.get(0).url);
    }

    @Test
    void declineWaitsForALaterApprovalOnTheSameInvoice() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(202, "")
                .answer(200, "[" + tx("DECLINED") + "]")
                .answer(200, "[" + tx("DECLINED") + "," + tx("APPROVED") + "]");
        HelcimTerminal term = immediate(t);
        term.setDeclineGrace(60000);
        TerminalResult r = await(term.collect(new TerminalPaymentRequest(1099, "CAD").setReference("INV-1")));
        assertTrue(r.isApproved());
    }
}
