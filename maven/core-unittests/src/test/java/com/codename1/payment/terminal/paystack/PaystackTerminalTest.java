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
package com.codename1.payment.terminal.paystack;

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

class PaystackTerminalTest extends UITestBase {
    private static final String PRESENT = "{\"status\":true,\"data\":{\"online\":true,\"available\":true}}";
    private static final String CREATED = "{\"status\":true,\"data\":{\"id\":7895939,"
            + "\"offline_reference\":\"4634337895939\",\"status\":\"pending\",\"paid\":false}}";
    private static final String PUSHED = "{\"status\":true,\"data\":{\"id\":\"616d721e8c5cd40a0cdd54a6\"}}";
    private static final String PENDING = "{\"status\":true,\"data\":{\"id\":7895939,\"status\":\"pending\","
            + "\"paid\":false}}";
    private static final String PAID = "{\"status\":true,\"data\":{\"id\":7895939,\"status\":\"success\","
            + "\"paid\":true,\"amount\":10000,\"currency\":\"NGN\",\"description\":\"order-7\"}}";

    private static PaystackTerminal immediate(ScriptedTransport t) {
        PaystackTerminal term = new PaystackTerminal("Z0R4orOU", "CUS_1", "sk_test") {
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
    void saleIsPushedAndPolledToPaid() {
        ScriptedTransport t = new ScriptedTransport().answer(200, PRESENT).answer(200, CREATED)
                .answer(200, PUSHED).answer(200, PENDING).answer(200, PAID);
        TerminalResult r = await(immediate(t).collect(new TerminalPaymentRequest(10000, "NGN")
                .setReference("order-7")));
        assertTrue(r.isApproved());
        assertEquals("7895939", r.getTransactionId());
        assertEquals(10000, r.getApprovedAmount());
        assertEquals("order-7", r.getReference());
        assertTrue(t.sent.get(0).url.endsWith("/terminal/Z0R4orOU/presence"));
        String create = t.sent.get(1).body;
        assertTrue(create.contains("\"customer\":\"CUS_1\"") && create.contains("\"amount\":10000")
                && create.contains("\"currency\":\"NGN\"") && create.contains("\"send_notification\":false"), create);
        assertTrue(t.sent.get(2).url.endsWith("/terminal/Z0R4orOU/event"));
        String push = t.sent.get(2).body;
        assertTrue(push.contains("\"type\":\"invoice\"") && push.contains("\"action\":\"process\"")
                && push.contains("\"id\":7895939") && push.contains("\"reference\":\"4634337895939\""), push);
        assertTrue(t.sent.get(4).url.endsWith("/paymentrequest/7895939"));
        assertEquals("Bearer sk_test", t.sent.get(0).headers.get("Authorization"));
    }

    @Test
    void failedIsDeclined() {
        ScriptedTransport t = new ScriptedTransport().answer(200, PRESENT).answer(200, CREATED)
                .answer(200, PUSHED).answer(200, "{\"status\":true,\"data\":{\"id\":7895939,\"status\":\"failed\"}}");
        assertEquals(TerminalResult.Status.DECLINED,
                await(immediate(t).collect(new TerminalPaymentRequest(100, "NGN"))).getStatus());
    }

    @Test
    void anOfflineTerminalFailsBeforeAnythingIsCreated() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"status\":true,\"data\":{\"online\":false,\"available\":false}}");
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "NGN")));
        assertFalse(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
        assertEquals(1, t.sent.size());
    }

    @Test
    void aLostCreateIsAPlainError() {
        ScriptedTransport t = new ScriptedTransport().answer(200, PRESENT).drop();
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "NGN")));
        assertFalse(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
    }

    @Test
    void aRefusedPushIsAPlainError() {
        ScriptedTransport t = new ScriptedTransport().answer(200, PRESENT).answer(200, CREATED)
                .answer(400, "{\"status\":false,\"message\":\"Terminal busy\"}");
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "NGN")));
        assertEquals("Terminal busy", e.getMessage());
    }

    @Test
    void aLostPushThatNeverSettlesIsUnknown() {
        ScriptedTransport t = new ScriptedTransport().answer(200, PRESENT).answer(200, CREATED).drop();
        PaystackTerminal term = immediate(t);
        term.setMaxWait(-1);
        Throwable e = failure(term.collect(new TerminalPaymentRequest(100, "NGN")));
        assertTrue(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
        assertEquals("7895939", ((TerminalOutcomeUnknownException) e).getTransactionId());
    }

    @Test
    void lookupAndUnsupportedOperations() {
        ScriptedTransport t = new ScriptedTransport().answer(200, PAID);
        PaystackTerminal term = immediate(t);
        assertTrue(await(term.lookup("7895939")).isApproved());
        assertFalse(term.supports(TerminalOperation.REFUND));
        assertTrue(failure(term.refund(new TerminalRefundRequest(100, "NGN").setOriginalTransactionId("1")))
                instanceof UnsupportedOperationException);
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "NGN").setPreAuthorization(true)))
                instanceof UnsupportedOperationException);
        term.cancel();
        assertEquals(1, t.sent.size(), "cancel sends nothing");
    }

    @Test
    void factoryReadsSettings() {
        PaystackTerminal.register();
        PaymentTerminal p = TerminalRegistry.create("paystack", new TerminalSettings()
                .set("terminalId", "Z0R4orOU").set("customer", "CUS_1").set("apiBase", "https://pos.example.com"));
        assertTrue(p instanceof PaystackTerminal);
        assertThrows(RuntimeException.class, () -> TerminalRegistry.create("paystack",
                new TerminalSettings().set("terminalId", "Z0R4orOU")));
    }
}
