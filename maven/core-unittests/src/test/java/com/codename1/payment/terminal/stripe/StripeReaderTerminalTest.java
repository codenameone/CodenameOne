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
package com.codename1.payment.terminal.stripe;

import com.codename1.junit.UITestBase;
import com.codename1.payment.terminal.ScriptedTransport;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.util.AsyncResource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// The server-driven reader flow against a scripted Stripe API.
class StripeReaderTerminalTest extends UITestBase {

    /// Runs scheduled polls at once instead of on a timer.
    static final class Immediate extends StripeReaderTerminal {
        Immediate(ScriptedTransport t) {
            super("tmr_1", "sk_test_x");
            setTransport(t);
        }

        @Override
        protected void schedule(int delay, Runnable task) {
            task.run();
        }
    }

    private static TerminalResult await(AsyncResource<TerminalResult> r) {
        assertTrue(r.isDone(), "answered");
        return r.get();
    }

    @Test
    void createsTheIntentProcessesAndPollsToSuccess() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"id\":\"pi_1\"}")
                .answer(200, "{\"id\":\"tmr_1\",\"action\":{\"status\":\"in_progress\"}}")
                .answer(200, "{\"id\":\"tmr_1\",\"action\":{\"status\":\"succeeded\"}}");
        TerminalResult r = await(new Immediate(t).collect(new TerminalPaymentRequest(450, "USD")));
        assertEquals(TerminalResult.Status.APPROVED, r.getStatus());
        assertEquals("pi_1", r.getTransactionId());
        assertEquals(3, t.sent.size());
        assertTrue(t.sent.get(0).url.endsWith("/v1/payment_intents"));
        assertTrue(t.sent.get(0).body.contains("currency=usd"), t.sent.get(0).body);
        assertTrue(t.sent.get(0).body.contains("card_present"));
        assertTrue(t.sent.get(1).url.endsWith("/v1/terminal/readers/tmr_1/process_payment_intent"));
        assertEquals("GET", t.sent.get(2).method);
        assertTrue(t.sent.get(0).headers.get("Authorization").startsWith("Bearer "));
    }

    @Test
    void anExistingIntentSkipsCreation() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"action\":{\"status\":\"succeeded\"}}");
        TerminalResult r = await(new Immediate(t).collect(
                new TerminalPaymentRequest(450, "USD").setProviderReference("pi_9")));
        assertTrue(r.isApproved());
        assertEquals(1, t.sent.size());
        assertTrue(t.sent.get(0).body.contains("payment_intent=pi_9"));
    }

    @Test
    void aDeclinedCardIsDeclined() {
        ScriptedTransport t = new ScriptedTransport().answer(200,
                "{\"action\":{\"status\":\"failed\",\"failure_code\":\"card_declined\","
                + "\"failure_message\":\"Your card was declined.\"}}");
        TerminalResult r = await(new Immediate(t).collect(
                new TerminalPaymentRequest(450, "USD").setProviderReference("pi_9")));
        assertEquals(TerminalResult.Status.DECLINED, r.getStatus());
        assertEquals("Your card was declined.", r.getMessage());
    }

    @Test
    void anApiErrorFailsTheRequest() {
        ScriptedTransport t = new ScriptedTransport().answer(400,
                "{\"error\":{\"message\":\"No such reader\"}}");
        AsyncResource<TerminalResult> r = new Immediate(t).collect(
                new TerminalPaymentRequest(450, "USD").setProviderReference("pi_9"));
        assertTrue(r.isDone());
        assertThrows(Exception.class, r::get);
    }

    @Test
    void oneAtATime() {
        StripeReaderTerminal term = new StripeReaderTerminal("tmr_1", "sk");
        term.setTransport(new com.codename1.payment.terminal.TerminalTransport() {
            @Override
            public void send(String m, String u, java.util.Map<String, String> h, String c, String b,
                    Callback cb) {
                // never answers
            }
        });
        term.collect(new TerminalPaymentRequest(1, "USD").setProviderReference("pi_1"));
        AsyncResource<TerminalResult> second = term.collect(
                new TerminalPaymentRequest(1, "USD").setProviderReference("pi_2"));
        assertTrue(second.isDone());
        assertThrows(Exception.class, second::get);
    }

    @Test
    void aTimeoutCancelsThenReportsWhatTheReaderDid() {
        // A card tapped as the deadline passed was charged: that is the
        // answer, not FAILED.
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"action\":{\"status\":\"in_progress\"}}")
                .answer(200, "{}")
                .answer(200, "{\"action\":{\"status\":\"succeeded\"}}");
        Immediate term = new Immediate(t);
        term.setMaxWait(-1);
        TerminalResult r = await(term.collect(
                new TerminalPaymentRequest(450, "USD").setProviderReference("pi_9")));
        assertTrue(r.isApproved(), String.valueOf(r));
        assertTrue(t.sent.get(1).url.endsWith("/cancel_action"));
    }

    @Test
    void aTimeoutWithTheActionClearedFails() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"action\":{\"status\":\"in_progress\"}}")
                .answer(200, "{}")
                .answer(200, "{\"action\":null}");
        Immediate term = new Immediate(t);
        term.setMaxWait(-1);
        TerminalResult r = await(term.collect(
                new TerminalPaymentRequest(450, "USD").setProviderReference("pi_9")));
        assertEquals(TerminalResult.Status.FAILED, r.getStatus());
    }

    @Test
    void aTimeoutWithNoAnswerGivesUpAsUnknown() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"action\":{\"status\":\"in_progress\"}}")
                .answer(200, "{}");
        for (int i = 0; i < 40; i++) {
            t.answer(200, "{\"action\":{\"status\":\"in_progress\"}}");
        }
        Immediate term = new Immediate(t);
        term.setMaxWait(-1);
        AsyncResource<TerminalResult> r = term.collect(
                new TerminalPaymentRequest(450, "USD").setProviderReference("pi_9"));
        assertTrue(r.isDone());
        // An error, not a FAILED result: the payment may still complete.
        Exception e = assertThrows(Exception.class, r::get);
        assertTrue(String.valueOf(e).contains("pi_9") || String.valueOf(e.getCause()).contains("pi_9"),
                String.valueOf(e));
    }

    @Test
    void theTimeoutsOwnCancelIsAFailureNotACancel() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"action\":{\"status\":\"in_progress\"}}")
                .answer(200, "{}")
                .answer(200, "{\"action\":{\"status\":\"failed\",\"failure_code\":\"action_canceled\"}}");
        Immediate term = new Immediate(t);
        term.setMaxWait(-1);
        TerminalResult r = await(term.collect(
                new TerminalPaymentRequest(450, "USD").setProviderReference("pi_9")));
        assertEquals(TerminalResult.Status.FAILED, r.getStatus());
    }

    @Test
    void cancelBeforeTheReaderHasThePaymentSendsNoCancelAction() {
        final java.util.List<String> urls = new java.util.ArrayList<String>();
        StripeReaderTerminal term = new StripeReaderTerminal("tmr_1", null);
        term.setTransport(new com.codename1.payment.terminal.TerminalTransport() {
            @Override
            public void send(String m, String u, java.util.Map<String, String> h, String c, String b,
                    Callback cb) {
                urls.add(u);
            }
        });
        term.collect(new TerminalPaymentRequest(450, "USD"));
        term.cancel();
        assertEquals(1, urls.size(), String.valueOf(urls));
        assertTrue(urls.get(0).endsWith("/v1/payment_intents"));
    }

    @Test
    void aTransientPollErrorKeepsPolling() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"action\":{\"status\":\"in_progress\"}}")
                .drop()
                .answer(503, "{\"error\":{\"message\":\"busy\"}}")
                .answer(429, "{}")
                .answer(200, "{\"action\":{\"status\":\"succeeded\"}}");
        TerminalResult r = await(new Immediate(t).collect(
                new TerminalPaymentRequest(450, "USD").setProviderReference("pi_9")));
        assertTrue(r.isApproved(), String.valueOf(r));
    }

    @Test
    void anotherPaymentsActionIsIgnored() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"action\":{\"type\":\"process_payment_intent\",\"status\":\"succeeded\","
                        + "\"process_payment_intent\":{\"payment_intent\":\"pi_old\"}}}")
                .answer(200, "{\"action\":{\"type\":\"process_payment_intent\",\"status\":\"failed\","
                        + "\"failure_code\":\"card_declined\","
                        + "\"process_payment_intent\":{\"payment_intent\":\"pi_9\"}}}");
        TerminalResult r = await(new Immediate(t).collect(
                new TerminalPaymentRequest(450, "USD").setProviderReference("pi_9")));
        assertEquals(TerminalResult.Status.DECLINED, r.getStatus());
    }

    @Test
    void aDeclineAfterCancelIsStillADecline() {
        StripeReaderTerminal term = new StripeReaderTerminal("tmr_1", null);
        StripeReaderTerminal.Payment p = new StripeReaderTerminal.Payment(
                new AsyncResource<TerminalResult>(), Long.MAX_VALUE);
        p.paymentIntentId = "pi_9";
        p.cancelRequested = true;
        java.util.Map<String, Object> action = new java.util.HashMap<String, Object>();
        action.put("status", "failed");
        action.put("failure_code", "card_declined");
        java.util.Map<String, Object> reader = new java.util.HashMap<String, Object>();
        reader.put("action", action);
        assertTrue(term.evaluate(p, reader));
        assertEquals(TerminalResult.Status.DECLINED, p.out.get().getStatus());
    }

    @Test
    void cancelWithTheActionClearedIsCanceled() {
        StripeReaderTerminal term = new StripeReaderTerminal("tmr_1", null);
        StripeReaderTerminal.Payment p = new StripeReaderTerminal.Payment(
                new AsyncResource<TerminalResult>(), Long.MAX_VALUE);
        p.cancelRequested = true;
        assertTrue(term.evaluate(p, new java.util.HashMap<String, Object>()));
        assertEquals(TerminalResult.Status.CANCELED, p.out.get().getStatus());
    }
}
