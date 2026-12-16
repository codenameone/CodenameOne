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
package com.codename1.payment.terminal.paytm;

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
import java.util.Calendar;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PaytmTerminalTest extends UITestBase {
    private static final String QUEUED = "{\"head\":{},\"body\":{\"resultStatus\":\"SUCCESS\",\"resultCode\":\"S\","
            + "\"resultCodeId\":\"EDC_0000\",\"resultMsg\":\"Success\",\"cpayId\":100005}}";

    private static String status(String st) {
        return "{\"head\":{},\"body\":{\"resultStatus\":\"SUCCESS\",\"txnStatus\":\"" + st + "\",\"Orders\":[{"
                + "\"status\":\"" + st + "\",\"amount\":50000,\"cardScheme\":\"RUPAY\",\"cardNo\":\"XXXX0001\","
                + "\"authCode\":\"204018\",\"aid\":\"A0000000031010\",\"tid\":\"7000123\"}]}}";
    }

    private static PaytmTerminal immediate(ScriptedTransport t) {
        PaytmTerminal term = new PaytmTerminal("TESTMID", "abcd", "https://pos.example.com/paytm") {
            @Override
            protected void schedule(int delay, Runnable task) {
                task.run();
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
    void saleIsQueuedAndPolledToApproved() {
        ScriptedTransport t = new ScriptedTransport().answer(200, QUEUED).answer(200, status("IN_QUEUE"))
                .answer(200, status("COMPLETED"));
        PaytmTerminal term = immediate(t);
        term.setSigner((api, fields) -> api + ":" + fields.get("merchantTxnId") + ":" + fields.get("cpayId"));
        TerminalResult r = await(term.collect(new TerminalPaymentRequest(50000, "INR").setReference("INV-1")));
        assertTrue(r.isApproved());
        assertEquals("100005", r.getTransactionId());
        assertEquals("INV-1", r.getReference());
        assertEquals(50000, r.getApprovedAmount());
        assertEquals("RUPAY", r.getReceipt().getBrand());
        assertEquals("XXXX0001", r.getReceipt().getMaskedPan());
        assertEquals("204018", r.getReceipt().getAuthorizationCode());
        assertEquals("https://pos.example.com/paytm/edc-integration-service/payment/request", t.sent.get(0).url);
        String body = t.sent.get(0).body;
        assertTrue(body.contains("\"txnAmount\":\"50000\"") && body.contains("\"merchantTxnId\":\"INV-1\"")
                && body.contains("\"mid\":\"TESTMID\"") && body.contains("\"clientId\":\"abcd\"")
                && body.contains("\"reqHash\":\"payment/request:INV-1:null\""), body);
        assertTrue(t.sent.get(2).url.contains("/edc-integration-service/txn/status?cpayId=100005&mid=TESTMID"));
        assertTrue(t.sent.get(2).body.contains("\"reqHash\":\"txn/status:null:100005\""), t.sent.get(2).body);
    }

    @Test
    void failedIsDeclinedAndExpiredIsCanceled() {
        ScriptedTransport t = new ScriptedTransport().answer(200, QUEUED).answer(200, status("FAILED"))
                .answer(200, QUEUED).answer(200, status("EXPIRED"));
        PaytmTerminal term = immediate(t);
        assertEquals(TerminalResult.Status.DECLINED,
                await(term.collect(new TerminalPaymentRequest(100, "INR"))).getStatus());
        assertEquals(TerminalResult.Status.CANCELED,
                await(term.collect(new TerminalPaymentRequest(100, "INR"))).getStatus());
        assertFalse(t.sent.get(0).body.contains("reqHash"), "a proxy adds the hash");
    }

    @Test
    void anUnreportedSaleIsUnknownAndCancelSendsNothing() {
        ScriptedTransport t = new ScriptedTransport().answer(200, QUEUED);
        PaytmTerminal term = new PaytmTerminal("TESTMID", null, "https://pos.example.com") {
            @Override
            protected void schedule(int delay, Runnable task) {
                // never polls
            }
        };
        term.setTransport(t);
        AsyncResource<TerminalResult> r = term.collect(new TerminalPaymentRequest(100, "INR"));
        assertFalse(r.isDone());
        assertTrue(failure(term.collect(new TerminalPaymentRequest(1, "INR"))) instanceof IllegalStateException);
        term.cancel();
        assertEquals(1, t.sent.size(), "no cancel request is documented");

        ScriptedTransport t2 = new ScriptedTransport().answer(200, QUEUED);
        PaytmTerminal late = immediate(t2);
        late.setMaxWait(-1);
        Throwable e = failure(late.collect(new TerminalPaymentRequest(100, "INR")));
        assertTrue(e instanceof TerminalOutcomeUnknownException);
        assertEquals("100005", ((TerminalOutcomeUnknownException) e).getTransactionId());
    }

    @Test
    void aFailResultIsAPlainError() {
        ScriptedTransport t = new ScriptedTransport().answer(200, "{\"body\":{\"resultStatus\":\"FAIL\","
                + "\"resultCodeId\":\"EDC_0019\",\"resultMsg\":\"Merchant not configured\"}}");
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "INR")));
        assertFalse(e instanceof TerminalOutcomeUnknownException);
        assertEquals("Merchant not configured", e.getMessage());
    }

    @Test
    void aLostOrFailedRequestIsUnknown() {
        ScriptedTransport t = new ScriptedTransport().drop().answer(503, "");
        PaytmTerminal term = immediate(t);
        Throwable e = failure(term.collect(new TerminalPaymentRequest(100, "INR").setReference("INV-9")));
        assertTrue(e instanceof TerminalOutcomeUnknownException);
        assertEquals("INV-9", ((TerminalOutcomeUnknownException) e).getTransactionId());
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "INR")))
                instanceof TerminalOutcomeUnknownException);
        assertEquals(2, t.sent.size());
    }

    @Test
    void unsupportedOperationsAndDates() {
        PaytmTerminal term = immediate(new ScriptedTransport());
        assertFalse(term.supports(TerminalOperation.REFUND));
        assertFalse(term.supports(TerminalOperation.LOOKUP));
        assertTrue(failure(term.refund(new TerminalRefundRequest(1, "INR").setOriginalTransactionId("1")))
                instanceof UnsupportedOperationException);
        assertTrue(failure(term.collect(new TerminalPaymentRequest(1, "USD"))) instanceof IllegalArgumentException);
        Calendar c = Calendar.getInstance();
        c.set(2023, Calendar.JUNE, 9, 5, 7, 3);
        assertEquals("2023-06-09 05:07:03", PaytmTerminal.formatDate(c));
    }

    @Test
    void factoryFromSettings() {
        PaytmTerminal.register();
        PaymentTerminal p = TerminalRegistry.create("paytm", new TerminalSettings().set("mid", "TESTMID")
                .set("apiBase", "https://pos.example.com/paytm"));
        assertTrue(p instanceof PaytmTerminal);
        assertTrue(p.supports(TerminalOperation.SALE));
    }
}
