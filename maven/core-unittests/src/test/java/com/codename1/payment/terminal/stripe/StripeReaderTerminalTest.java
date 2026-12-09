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
        // The fourth request reads the PaymentIntent's details; unanswered,
        // the approval still stands.
        assertEquals(4, t.sent.size());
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
        assertEquals(2, t.sent.size());
        assertTrue(t.sent.get(0).body.contains("payment_intent=pi_9"));
        assertTrue(t.sent.get(0).body.contains("skip_tipping"));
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
                .answer(200, "{\"action\":null}")
                .answer(200, "{\"id\":\"pi_9\",\"status\":\"requires_payment_method\"}");
        Immediate term = new Immediate(t);
        term.setMaxWait(-1);
        TerminalResult r = await(term.collect(
                new TerminalPaymentRequest(450, "USD").setProviderReference("pi_9")));
        assertEquals(TerminalResult.Status.FAILED, r.getStatus());
    }

    @Test
    void aTimeoutRacedByATapReportsTheApproval() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"action\":{\"status\":\"in_progress\"}}")
                .answer(200, "{}")
                .answer(200, "{\"action\":null}")
                .answer(200, "{\"id\":\"pi_9\",\"status\":\"succeeded\",\"amount_received\":450,"
                        + "\"currency\":\"usd\"}");
        Immediate term = new Immediate(t);
        term.setMaxWait(-1);
        TerminalResult r = await(term.collect(
                new TerminalPaymentRequest(450, "USD").setProviderReference("pi_9")));
        assertTrue(r.isApproved(), String.valueOf(r));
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
        term.setTransport(new ScriptedTransport().answer(200, "{\"status\":\"canceled\"}"));
        StripeReaderTerminal.Payment p = new StripeReaderTerminal.Payment(
                new AsyncResource<TerminalResult>(), Long.MAX_VALUE);
        p.cancelRequested = true;
        assertTrue(term.evaluate(p, new java.util.HashMap<String, Object>()));
        assertEquals(TerminalResult.Status.CANCELED, p.out.get().getStatus());
    }

    @Test
    void approvalCarriesAmountsTipAndCardFields() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"id\":\"pi_1\"}")
                .answer(200, "{\"action\":{\"status\":\"succeeded\"}}")
                .answer(200, "{\"id\":\"pi_1\",\"status\":\"succeeded\",\"amount\":1100,"
                        + "\"amount_received\":1100,\"currency\":\"usd\",\"amount_details\":{\"tip\":{\"amount\":100}},"
                        + "\"metadata\":{\"reference\":\"order-1\"},\"latest_charge\":{\"payment_method_details\":"
                        + "{\"card_present\":{\"brand\":\"visa\",\"last4\":\"4242\",\"read_method\":\"contactless_emv\","
                        + "\"receipt\":{\"authorization_code\":\"A1\",\"cardholder_verification_method\":\"online_pin\"}}}}}");
        TerminalResult r = await(new Immediate(t).collect(new TerminalPaymentRequest(1000, "USD")
                .setReference("order-1").setAskForTip(true)));
        assertTrue(r.isApproved());
        assertEquals(1100, r.getApprovedAmount());
        assertEquals(100, r.getTipAmount());
        assertEquals("USD", r.getCurrency());
        assertEquals("order-1", r.getReference());
        assertEquals("visa", r.getReceipt().getBrand());
        assertEquals(com.codename1.payment.terminal.CardReceipt.EntryMode.CONTACTLESS, r.getReceipt().getEntryMode());
        assertEquals(com.codename1.payment.terminal.CardReceipt.Verification.PIN, r.getReceipt().getVerification());
        assertTrue(t.sent.get(0).body.contains("metadata%5Breference%5D=order-1"));
        assertTrue(t.sent.get(1).body.contains("amount_eligible%5D=1000"), t.sent.get(1).body);
    }

    @Test
    void preAuthorizationUsesManualCaptureAndCaptures() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"id\":\"pi_1\"}")
                .answer(200, "{\"action\":{\"status\":\"succeeded\"}}")
                .answer(200, "{\"id\":\"pi_1\",\"status\":\"requires_capture\",\"amount\":500,"
                        + "\"amount_capturable\":500,\"currency\":\"usd\"}")
                .answer(200, "{\"id\":\"pi_1\",\"status\":\"succeeded\",\"amount_received\":450,\"currency\":\"usd\"}");
        Immediate term = new Immediate(t);
        TerminalResult auth = await(term.collect(new TerminalPaymentRequest(500, "USD").setPreAuthorization(true)));
        assertTrue(auth.isApproved());
        assertEquals(500, auth.getApprovedAmount());
        assertTrue(t.sent.get(0).body.contains("capture_method=manual"));
        TerminalResult cap = await(term.capture("pi_1", 450, "USD"));
        assertTrue(cap.isApproved());
        assertEquals(450, cap.getApprovedAmount());
        assertTrue(t.sent.get(3).url.endsWith("/v1/payment_intents/pi_1/capture"));
        assertTrue(t.sent.get(3).body.contains("amount_to_capture=450"));
    }

    @Test
    void refundsByPaymentIntentAndRefusesUnlinked() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"id\":\"re_1\",\"status\":\"succeeded\",\"amount\":300,\"currency\":\"usd\"}");
        Immediate term = new Immediate(t);
        TerminalResult r = await(term.refund(new com.codename1.payment.terminal.TerminalRefundRequest(300, "USD")
                .setOriginalTransactionId("pi_1")));
        assertTrue(r.isApproved());
        assertEquals("re_1", r.getTransactionId());
        assertTrue(t.sent.get(0).url.endsWith("/v1/refunds"));
        AsyncResource<TerminalResult> unlinked = term.refund(
                new com.codename1.payment.terminal.TerminalRefundRequest(300, "USD"));
        assertTrue(unlinked.isDone());
        assertThrowsAsync(unlinked, UnsupportedOperationException.class);
    }

    @Test
    void aLostCaptureAnswerIsAnUnknownOutcome() {
        ScriptedTransport t = new ScriptedTransport().drop();
        AsyncResource<TerminalResult> r = new Immediate(t).capture("pi_1", 450, "USD");
        assertThrowsAsync(r, com.codename1.payment.terminal.TerminalOutcomeUnknownException.class);
    }

    @Test
    void aCanceledIntentIsASuccessfulReversal() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"id\":\"pi_1\",\"status\":\"canceled\",\"amount\":500,\"currency\":\"usd\"}");
        TerminalResult r = await(new Immediate(t).reverse("pi_1"));
        assertTrue(r.isApproved());
        assertTrue(t.sent.get(0).url.endsWith("/v1/payment_intents/pi_1/cancel"));
    }

    @Test
    void aDeclineKeepsTheReference() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"id\":\"pi_1\"}")
                .answer(200, "{\"action\":{\"status\":\"failed\",\"failure_code\":\"card_declined\"}}");
        TerminalResult r = await(new Immediate(t).collect(new TerminalPaymentRequest(100, "USD").setReference("o-1")));
        assertEquals(TerminalResult.Status.DECLINED, r.getStatus());
        assertEquals("o-1", r.getReference());
        assertEquals(-1, r.getApprovedAmount());
    }

    @Test
    void lookupFindsByReference() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"data\":[{\"id\":\"pi_7\",\"status\":\"canceled\",\"amount\":100,\"currency\":\"usd\"}]}")
                .answer(200, "{\"data\":[]}");
        Immediate term = new Immediate(t);
        TerminalResult r = await(term.lookup("order-7"));
        assertEquals(TerminalResult.Status.CANCELED, r.getStatus());
        assertEquals("pi_7", r.getTransactionId());
        assertTrue(t.sent.get(0).url.contains("/v1/payment_intents/search"));
        AsyncResource<TerminalResult> missing = term.lookup("order-8");
        // Search lags writes: not found is not proof nothing was charged.
        assertThrowsAsync(missing, com.codename1.payment.terminal.TerminalOutcomeUnknownException.class);
    }

    @Test
    void unsupportedOptionsAreRefusedUpFront() {
        ScriptedTransport t = new ScriptedTransport();
        AsyncResource<TerminalResult> r = new Immediate(t).collect(
                new TerminalPaymentRequest(1000, "USD").setCashbackAmount(200));
        assertThrowsAsync(r, UnsupportedOperationException.class);
        assertEquals(0, t.sent.size());
    }

    static void assertThrowsAsync(AsyncResource<?> r, Class<? extends Throwable> type) {
        assertTrue(r.isDone(), "answered");
        Throwable[] seen = new Throwable[1];
        r.except(e -> seen[0] = e);
        assertNotNull(seen[0], "failed");
        Throwable e = seen[0];
        while (!type.isInstance(e) && e.getCause() != null && e.getCause() != e) {
            e = e.getCause();
        }
        assertTrue(type.isInstance(e), "expected " + type.getSimpleName() + " but got " + seen[0]);
    }
}
