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
package com.codename1.payment.terminal.mollie;

import com.codename1.junit.UITestBase;
import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.ScriptedTransport;
import com.codename1.payment.terminal.TerminalOutcomeUnknownException;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalRefundRequest;
import com.codename1.payment.terminal.TerminalRegistry;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.TerminalSettings;
import com.codename1.util.AsyncResource;
import org.junit.jupiter.api.Test;
import com.codename1.payment.terminal.ProviderSupport;

import static org.junit.jupiter.api.Assertions.*;

class MollieTerminalTest extends UITestBase {
    private static final String PAID = "{\"id\":\"tr_1\",\"status\":\"paid\",\"description\":\"order-7\","
            + "\"amount\":{\"currency\":\"EUR\",\"value\":\"12.50\"},\"details\":{\"terminalId\":\"term_1\","
            + "\"cardLabel\":\"Visa\",\"cardNumber\":\"1234\"}}";

    private static MollieTerminal immediate(ScriptedTransport t) {
        MollieTerminal term = new MollieTerminal("term_1", "test_key") {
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
    void saleIsPolledToPaid() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(201, "{\"id\":\"tr_1\",\"status\":\"open\"}")
                .answer(200, "{\"id\":\"tr_1\",\"status\":\"open\"}")
                .answer(200, PAID);
        TerminalResult r = await(immediate(t).collect(new TerminalPaymentRequest(1250, "eur")
                .setReference("order-7")));
        assertTrue(r.isApproved());
        assertEquals("tr_1", r.getTransactionId());
        assertEquals(1250, r.getApprovedAmount());
        assertEquals("Visa", r.getReceipt().getBrand());
        assertEquals("**** **** **** 1234", r.getReceipt().getMaskedPan());
        String body = t.sent.get(0).body;
        assertTrue(body.contains("\"value\":\"12.50\"") && body.contains("\"currency\":\"EUR\""), body);
        assertTrue(body.contains("\"method\":\"pointofsale\"") && body.contains("\"terminalId\":\"term_1\""), body);
        assertEquals("Bearer test_key", t.sent.get(0).headers.get("Authorization"));
        assertNotNull(t.sent.get(0).headers.get("Idempotency-Key"));
        assertTrue(t.sent.get(2).url.endsWith("/v2/payments/tr_1"));
    }

    @Test
    void failedIsDeclinedWithTheReason() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(201, "{\"id\":\"tr_1\",\"status\":\"failed\",\"statusReason\":"
                        + "{\"code\":\"insufficient_funds\",\"message\":\"Insufficient funds\"}}");
        TerminalResult r = await(immediate(t).collect(new TerminalPaymentRequest(100, "EUR")));
        assertEquals(TerminalResult.Status.DECLINED, r.getStatus());
        assertEquals("Insufficient funds", r.getMessage());
    }

    @Test
    void cancelDeletesTheOpenPayment() {
        ScriptedTransport t = new ScriptedTransport().answer(201, "{\"id\":\"tr_1\",\"status\":\"open\"}");
        MollieTerminal term = new MollieTerminal("term_1", null) {
            @Override
            protected void schedule(int delay, Runnable task) {
                // never polls
            }
        };
        term.setTransport(t);
        AsyncResource<TerminalResult> r = term.collect(new TerminalPaymentRequest(100, "EUR"));
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "EUR"))) instanceof IllegalStateException);
        term.cancel();
        assertEquals("DELETE", t.sent.get(1).method);
        assertTrue(t.sent.get(1).url.endsWith("/v2/payments/tr_1"));
        assertNull(t.sent.get(0).headers.get("Authorization"));
        assertFalse(r.isDone(), "the poll, not the cancel, decides");
    }

    @Test
    void aLostCreateIsRetriedWithTheSameKey() {
        ScriptedTransport t = new ScriptedTransport().drop().answer(409, "{}")
                .answer(201, "{\"id\":\"tr_1\",\"status\":\"canceled\"}");
        assertEquals(TerminalResult.Status.CANCELED,
                await(immediate(t).collect(new TerminalPaymentRequest(100, "EUR"))).getStatus());
        String key = t.sent.get(0).headers.get("Idempotency-Key");
        assertEquals(key, t.sent.get(1).headers.get("Idempotency-Key"));
        assertEquals(key, t.sent.get(2).headers.get("Idempotency-Key"));
    }

    @Test
    void aCreateLostForGoodIsUnknown() {
        ScriptedTransport t = new ScriptedTransport().drop().drop().answer(503, "{}").drop();
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "EUR")));
        assertTrue(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
    }

    @Test
    void aRefusedCreateIsAPlainError() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(422, "{\"status\":422,\"detail\":\"Terminal offline\"}");
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "EUR")));
        assertEquals("Terminal offline", e.getMessage());
        assertFalse(e instanceof TerminalOutcomeUnknownException);
    }

    @Test
    void anOpenPaymentPastTheDeadlineIsUnknown() {
        ScriptedTransport t = new ScriptedTransport().answer(201, "{\"id\":\"tr_9\",\"status\":\"open\"}");
        MollieTerminal term = immediate(t);
        term.setMaxWait(-1);
        Throwable e = failure(term.collect(new TerminalPaymentRequest(100, "EUR")));
        assertTrue(e instanceof TerminalOutcomeUnknownException);
        assertEquals("tr_9", ((TerminalOutcomeUnknownException) e).getTransactionId());
    }

    @Test
    void refundAndLookup() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(201, "{\"id\":\"re_1\",\"status\":\"pending\","
                        + "\"amount\":{\"currency\":\"EUR\",\"value\":\"2.05\"}}")
                .drop().drop().drop().drop()
                .answer(200, PAID);
        MollieTerminal term = immediate(t);
        TerminalResult rf = await(term.refund(new TerminalRefundRequest(205, "EUR")
                .setOriginalTransactionId("tr_1")));
        assertTrue(rf.isApproved());
        assertEquals("re_1", rf.getTransactionId());
        assertEquals(205, rf.getApprovedAmount());
        assertTrue(t.sent.get(0).url.endsWith("/v2/payments/tr_1/refunds"));
        assertTrue(t.sent.get(0).body.contains("\"value\":\"2.05\""));
        assertTrue(failure(term.refund(new TerminalRefundRequest(205, "EUR").setOriginalTransactionId("tr_1")))
                instanceof TerminalOutcomeUnknownException);
        assertTrue(await(term.lookup("tr_1")).isApproved());
        assertTrue(failure(term.refund(new TerminalRefundRequest(1, "EUR")))
                instanceof UnsupportedOperationException);
        assertTrue(failure(term.collect(new TerminalPaymentRequest(1, "EUR").setPreAuthorization(true)))
                instanceof UnsupportedOperationException);
    }

    @Test
    void amountsFollowTheCurrency() {
        assertEquals("{\"currency\":\"JPY\",\"value\":\"500\"}", MollieTerminal.money(500, "jpy"));
        assertEquals("{\"currency\":\"EUR\",\"value\":\"0.07\"}", MollieTerminal.money(7, "EUR"));
        assertEquals(1000, ProviderSupport.fromDecimal("10.00", "EUR"));
        assertEquals(1050, ProviderSupport.fromDecimal("10.5", "EUR"));
    }

    @Test
    void factoryFromSettings() {
        MollieTerminal.register();
        PaymentTerminal p = TerminalRegistry.create("mollie", new TerminalSettings().set("terminalId", "term_1")
                .set("apiBase", "https://pos.example.com/mollie"));
        assertTrue(p instanceof MollieTerminal);
        ScriptedTransport t = new ScriptedTransport().answer(200, PAID);
        ((MollieTerminal) p).setTransport(t);
        p.lookup("tr_1");
        assertEquals("https://pos.example.com/mollie/v2/payments/tr_1", t.sent.get(0).url);
    }
}
