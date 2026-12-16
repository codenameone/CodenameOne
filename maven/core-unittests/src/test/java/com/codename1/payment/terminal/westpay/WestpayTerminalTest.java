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
package com.codename1.payment.terminal.westpay;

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

class WestpayTerminalTest extends UITestBase {
    private static final String LOGIN_OK = "{\"SaleToPOIResponse\":{\"LoginResponse\":{\"Response\":"
            + "{\"Result\":\"Success\"}},\"MessageHeader\":{\"MessageCategory\":\"Login\"}}}";
    private static final String APPROVED = "{\"SaleToPOIResponse\":{\"PaymentResponse\":{\"Response\":"
            + "{\"Result\":\"Success\"},\"SaleData\":{\"SaleTransactionID\":{\"TransactionID\":\"149\"}},"
            + "\"POIData\":{\"POITransactionID\":{\"TransactionID\":\"800052501091\","
            + "\"TimeStamp\":\"2026-01-08T14:23:24.152+05:30\"}},"
            + "\"PaymentResult\":{\"PaymentType\":\"Normal\",\"CardData\":{\"MaskedPAN\":\"411111******1111\","
            + "\"EntryMode\":\"ICC\"},\"AmountsResp\":{\"Currency\":\"SEK\",\"AuthorizedAmount\":\"200.00\","
            + "\"TipAmount\":\"10.00\"}},\"PaymentReceipt\":[{\"DocumentQualifier\":\"CustomerReceipt\","
            + "\"OutputContent\":{\"OutputFormat\":\"Text\",\"OutputText\":[{\"Text\":\"PAID\"}]}}]},"
            + "\"MessageHeader\":{\"MessageCategory\":\"Payment\"}}}";

    private static WestpayTerminal terminal(ScriptedTransport t) {
        WestpayTerminal term = new WestpayTerminal("https://10.0.0.6:8443", "T-1");
        term.setTransport(t);
        return term;
    }

    private static Throwable error(AsyncResource<?> r) {
        assertTrue(r.isDone(), "answered");
        Throwable[] seen = new Throwable[1];
        r.except(e -> seen[0] = e);
        assertNotNull(seen[0], "failed");
        return seen[0];
    }

    @Test
    void saleWithTipIsApproved() {
        ScriptedTransport t = new ScriptedTransport().answer(200, LOGIN_OK).answer(200, APPROVED);
        TerminalResult r = terminal(t).collect(new TerminalPaymentRequest(19000, "SEK")
                .setReference("149").setAskForTip(true)).get();
        assertTrue(r.isApproved());
        assertEquals("800052501091", r.getTransactionId());
        assertEquals(20000, r.getApprovedAmount());
        assertEquals(1000, r.getTipAmount());
        assertEquals("411111******1111", r.getReceipt().getMaskedPan());
        assertEquals("PAID", r.getReceipt().getCustomerReceipt()[0]);
        assertEquals("https://10.0.0.6:8443/nexo", t.sent.get(1).url);
        String body = t.sent.get(1).body;
        assertTrue(body.contains("\"RequestedAmount\":\"190.00\""), body);
        assertTrue(body.contains("\"DisableTip\":\"false\""), body);
        assertFalse(body.contains("SaleID"), body);
        assertTrue(t.sent.get(0).body.contains("\"LoginRequest\""));
    }

    @Test
    void refusalIsDeclined() {
        ScriptedTransport t = new ScriptedTransport().answer(200, LOGIN_OK).answer(200,
                "{\"SaleToPOIResponse\":{\"PaymentResponse\":{\"Response\":{\"Result\":\"Failure\","
                + "\"ErrorCondition\":\"Refusal\",\"AdditionalResponse\":\"Declined by issuer\"}}}}");
        TerminalResult r = terminal(t).collect(new TerminalPaymentRequest(100, "SEK")).get();
        assertEquals(TerminalResult.Status.DECLINED, r.getStatus());
        assertEquals("Declined by issuer", r.getMessage());
    }

    @Test
    void customerCancelOnTheTerminalIsCanceled() {
        ScriptedTransport t = new ScriptedTransport().answer(200, LOGIN_OK).answer(200,
                "{\"SaleToPOIResponse\":{\"PaymentResponse\":{\"Response\":{\"Result\":\"Failure\","
                + "\"ErrorCondition\":\"Cancel\"}}}}");
        WestpayTerminal term = terminal(t);
        assertFalse(term.supports(TerminalOperation.LOOKUP));
        assertEquals(TerminalResult.Status.CANCELED,
                term.collect(new TerminalPaymentRequest(100, "SEK")).get().getStatus());
        term.cancel();
        assertEquals(2, t.sent.size(), "no AbortRequest: Westpay documents none");
    }

    @Test
    void failureBeforeAcceptanceIsAnError() {
        ScriptedTransport t = new ScriptedTransport().drop();
        Throwable e = error(terminal(t).collect(new TerminalPaymentRequest(100, "SEK")));
        assertFalse(e instanceof TerminalOutcomeUnknownException);
    }

    @Test
    void lostAnswerIsUnknownNotDeclined() {
        ScriptedTransport t = new ScriptedTransport().answer(200, LOGIN_OK).drop();
        Throwable e = error(terminal(t).collect(new TerminalPaymentRequest(100, "SEK")));
        assertTrue(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
        assertEquals(2, t.sent.size());
    }

    @Test
    void refundAndReversal() {
        ScriptedTransport t = new ScriptedTransport().answer(200, LOGIN_OK).answer(200, APPROVED)
                .answer(200, "{\"SaleToPOIResponse\":{\"ReversalResponse\":{\"Response\":{\"Result\":\"Success\"}}}}")
                .answer(200, APPROVED);
        WestpayTerminal term = terminal(t);
        TerminalResult r = term.collect(new TerminalPaymentRequest(20000, "SEK")).get();
        assertEquals(TerminalResult.Status.APPROVED, term.reverse(r.getTransactionId()).get().getStatus());
        assertTrue(t.sent.get(2).body.contains("\"TimeStamp\":\"2026-01-08T14:23:24.152+05:30\""));
        assertTrue(term.refund(new TerminalRefundRequest(500, "SEK")).get().isApproved());
        assertTrue(t.sent.get(3).body.contains("\"PaymentType\":\"Refund\""));
        assertNotNull(error(term.refund(new TerminalRefundRequest(500, "SEK").setOriginalTransactionId("x"))));
    }

    @Test
    void factoryReadsSettings() {
        WestpayTerminal.register();
        PaymentTerminal p = TerminalRegistry.create("westpay", new TerminalSettings()
                .set("url", "https://10.0.0.6:8443").set("poiId", "T-1"));
        assertTrue(p instanceof WestpayTerminal);
        assertTrue(p.supports(TerminalOperation.TIPPING));
    }
}
