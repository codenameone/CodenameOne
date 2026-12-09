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
package com.codename1.payment.terminal.mercadopago;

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

class MercadoPagoTerminalTest extends UITestBase {
    private static String order(String status, String payStatus, String detail) {
        return "{\"id\":\"ORD1\",\"status\":\"" + status + "\",\"external_reference\":\"order-7\","
                + "\"currency\":\"ARS\",\"transactions\":{\"payments\":[{\"id\":\"PAY1\",\"amount\":\"12.50\","
                + "\"status\":\"" + payStatus + "\",\"status_detail\":\"" + detail + "\","
                + "\"payment_method\":{\"id\":\"master\",\"type\":\"credit_card\"}}]}}";
    }

    private static final String PROCESSED = order("processed", "processed", "accredited");

    private static MercadoPagoTerminal immediate(ScriptedTransport t) {
        MercadoPagoTerminal term = new MercadoPagoTerminal("TERM_1", "test_token") {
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
    void saleIsPolledToProcessed() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(201, order("created", "created", "created"))
                .answer(200, order("at_terminal", "at_terminal", "at_terminal"))
                .answer(200, PROCESSED);
        TerminalResult r = await(immediate(t).collect(new TerminalPaymentRequest(1250, "ARS")
                .setReference("order-7")));
        assertTrue(r.isApproved());
        assertEquals("ORD1", r.getTransactionId());
        assertEquals(1250, r.getApprovedAmount());
        assertEquals("master", r.getReceipt().getBrand());
        String body = t.sent.get(0).body;
        assertTrue(body.contains("\"type\":\"point\"") && body.contains("\"terminal_id\":\"TERM_1\""), body);
        assertTrue(body.contains("\"amount\":\"12.50\"") && body.contains("\"external_reference\":\"order-7\""),
                body);
        assertEquals("Bearer test_token", t.sent.get(0).headers.get("Authorization"));
        assertNotNull(t.sent.get(0).headers.get("X-Idempotency-Key"));
        assertTrue(t.sent.get(0).url.endsWith("/v1/orders"));
        assertTrue(t.sent.get(2).url.endsWith("/v1/orders/ORD1"));
    }

    @Test
    void failedIsDeclinedButInReviewIsUnknown() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(201, order("failed", "failed", "insufficient_amount"))
                .answer(201, order("failed", "failed", "in_review"));
        MercadoPagoTerminal term = immediate(t);
        TerminalResult r = await(term.collect(new TerminalPaymentRequest(100, "ARS")));
        assertEquals(TerminalResult.Status.DECLINED, r.getStatus());
        assertEquals("insufficient_amount", r.getMessage());
        Throwable e = failure(term.collect(new TerminalPaymentRequest(100, "ARS")));
        assertTrue(e instanceof TerminalOutcomeUnknownException);
        assertEquals("ORD1", ((TerminalOutcomeUnknownException) e).getTransactionId());
    }

    @Test
    void cancelPostsToTheOrder() {
        ScriptedTransport t = new ScriptedTransport().answer(201, order("created", "created", "created"));
        MercadoPagoTerminal term = new MercadoPagoTerminal("TERM_1", null) {
            @Override
            protected void schedule(int delay, Runnable task) {
                // never polls
            }
        };
        term.setTransport(t);
        AsyncResource<TerminalResult> r = term.collect(new TerminalPaymentRequest(100, "ARS"));
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "ARS"))) instanceof IllegalStateException);
        term.cancel();
        assertEquals("POST", t.sent.get(1).method);
        assertTrue(t.sent.get(1).url.endsWith("/v1/orders/ORD1/cancel"));
        assertEquals("at_terminal", t.sent.get(1).headers.get("x-allow-cancelable-status"));
        assertNotNull(t.sent.get(1).headers.get("X-Idempotency-Key"));
        assertNull(t.sent.get(0).headers.get("Authorization"));
        assertFalse(r.isDone(), "the poll, not the cancel, decides");
    }

    @Test
    void aLostCreateIsRetriedWithTheSameKey() {
        ScriptedTransport t = new ScriptedTransport().drop().answer(500, "{}")
                .answer(201, order("canceled", "canceled", "canceled_by_api"));
        assertEquals(TerminalResult.Status.CANCELED,
                await(immediate(t).collect(new TerminalPaymentRequest(100, "ARS"))).getStatus());
        String key = t.sent.get(0).headers.get("X-Idempotency-Key");
        assertEquals(key, t.sent.get(1).headers.get("X-Idempotency-Key"));
        assertEquals(key, t.sent.get(2).headers.get("X-Idempotency-Key"));
    }

    @Test
    void aCreateLostForGoodIsUnknown() {
        ScriptedTransport t = new ScriptedTransport().drop().drop().answer(503, "{}").drop();
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "ARS")));
        assertTrue(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
    }

    @Test
    void aRefusedCreateIsAPlainError() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(400, "{\"message\":\"terminal not found\"}");
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "ARS")));
        assertEquals("terminal not found", e.getMessage());
        assertFalse(e instanceof TerminalOutcomeUnknownException);
    }

    @Test
    void anOpenOrderPastTheDeadlineIsUnknown() {
        ScriptedTransport t = new ScriptedTransport().answer(201, order("at_terminal", "at_terminal", "x"));
        MercadoPagoTerminal term = immediate(t);
        term.setMaxWait(-1);
        Throwable e = failure(term.collect(new TerminalPaymentRequest(100, "ARS")));
        assertTrue(e instanceof TerminalOutcomeUnknownException);
        assertEquals("ORD1", ((TerminalOutcomeUnknownException) e).getTransactionId());
    }

    @Test
    void fullAndPartialRefundsAndLookup() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, PROCESSED)
                .answer(201, "{\"id\":\"ORD1\",\"status\":\"refunded\",\"status_detail\":\"refunded\"}")
                .answer(200, PROCESSED)
                .answer(201, "{\"id\":\"ORD1\",\"status\":\"processed\",\"status_detail\":\"partially_refunded\"}")
                .answer(200, PROCESSED)
                .drop().drop().drop().drop()
                .answer(200, PROCESSED);
        MercadoPagoTerminal term = immediate(t);
        TerminalResult full = await(term.refund(new TerminalRefundRequest(1250, "ARS")
                .setOriginalTransactionId("ORD1")));
        assertTrue(full.isApproved());
        assertTrue(t.sent.get(1).url.endsWith("/v1/orders/ORD1/refund"));
        assertNull(t.sent.get(1).body, "a total refund sends no body");
        TerminalResult part = await(term.refund(new TerminalRefundRequest(205, "ARS")
                .setOriginalTransactionId("ORD1")));
        assertTrue(part.isApproved());
        assertEquals("partially_refunded", part.getMessage());
        String body = t.sent.get(3).body;
        assertTrue(body.contains("\"id\":\"PAY1\"") && body.contains("\"amount\":\"2.05\""), body);
        assertTrue(failure(term.refund(new TerminalRefundRequest(1250, "ARS").setOriginalTransactionId("ORD1")))
                instanceof TerminalOutcomeUnknownException);
        assertTrue(await(term.lookup("ORD1")).isApproved());
        assertTrue(failure(term.refund(new TerminalRefundRequest(1, "ARS")))
                instanceof UnsupportedOperationException);
        assertTrue(failure(term.collect(new TerminalPaymentRequest(1, "ARS").setPreAuthorization(true)))
                instanceof UnsupportedOperationException);
    }

    @Test
    void amountsFollowTheCurrency() {
        assertEquals("500", ProviderSupport.toDecimal(500, "clp"));
        assertEquals("0.07", ProviderSupport.toDecimal(7, "BRL"));
        assertEquals(1050, ProviderSupport.fromDecimal("10.5", "ARS"));
    }

    @Test
    void factoryFromSettings() {
        MercadoPagoTerminal.register();
        PaymentTerminal p = TerminalRegistry.create("mercadopago", new TerminalSettings()
                .set("terminalId", "TERM_1").set("apiBase", "https://pos.example.com/mp"));
        assertTrue(p instanceof MercadoPagoTerminal);
        ScriptedTransport t = new ScriptedTransport().answer(200, PROCESSED);
        ((MercadoPagoTerminal) p).setTransport(t);
        p.lookup("ORD1");
        assertEquals("https://pos.example.com/mp/v1/orders/ORD1", t.sent.get(0).url);
    }

    @Test
    void aRefusedRetryIsUnknownNotAFailure() {
        ScriptedTransport t = new ScriptedTransport().drop()
                .answer(409, "{\"message\":\"idempotency key already in use\"}");
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "ARS")));
        assertTrue(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
    }
}
