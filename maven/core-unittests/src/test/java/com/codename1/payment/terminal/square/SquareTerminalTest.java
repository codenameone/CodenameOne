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
package com.codename1.payment.terminal.square;

import com.codename1.junit.UITestBase;
import com.codename1.payment.terminal.CardReceipt;
import com.codename1.payment.terminal.ScriptedTransport;
import com.codename1.payment.terminal.TerminalOutcomeUnknownException;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalRefundRequest;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.util.AsyncResource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SquareTerminalTest extends UITestBase {
    private static final String PAYMENT = "{\"payment\":{\"id\":\"pay_1\",\"status\":\"COMPLETED\","
            + "\"reference_id\":\"o-1\",\"total_money\":{\"amount\":1100,\"currency\":\"USD\"},"
            + "\"tip_money\":{\"amount\":100,\"currency\":\"USD\"},\"card_details\":{\"entry_method\":\"EMV\","
            + "\"auth_result_code\":\"X1\",\"verification_method\":\"PIN\","
            + "\"card\":{\"card_brand\":\"VISA\",\"last_4\":\"1111\"}}}}";

    private static SquareTerminal immediate(ScriptedTransport t) {
        SquareTerminal term = new SquareTerminal("dev1", "tok") {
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
    void checkoutPollsToCompletionAndReadsThePayment() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"checkout\":{\"id\":\"co_1\",\"status\":\"PENDING\"}}")
                .answer(200, "{\"checkout\":{\"id\":\"co_1\",\"status\":\"IN_PROGRESS\"}}")
                .answer(200, "{\"checkout\":{\"id\":\"co_1\",\"status\":\"COMPLETED\",\"payment_ids\":[\"pay_1\"]}}")
                .answer(200, PAYMENT);
        TerminalResult r = await(immediate(t).collect(new TerminalPaymentRequest(1000, "usd")
                .setReference("o-1").setAskForTip(true)));
        assertTrue(r.isApproved());
        assertEquals("pay_1", r.getTransactionId());
        assertEquals(1100, r.getApprovedAmount());
        assertEquals(100, r.getTipAmount());
        assertEquals("o-1", r.getReference());
        assertEquals("VISA", r.getReceipt().getBrand());
        assertEquals(CardReceipt.EntryMode.CHIP, r.getReceipt().getEntryMode());
        assertEquals(CardReceipt.Verification.PIN, r.getReceipt().getVerification());
        String create = t.sent.get(0).body;
        assertTrue(create.contains("\"currency\":\"USD\""), create);
        assertTrue(create.contains("\"allow_tipping\":true"));
        assertTrue(create.contains("\"device_id\":\"dev1\""));
        assertTrue(create.contains("idempotency_key"));
        assertEquals("tok", t.sent.get(0).headers.get("Authorization").substring(7));
        assertNotNull(t.sent.get(0).headers.get("Square-Version"));
    }

    @Test
    void aTimedOutCheckoutFailsAndACanceledOneCancels() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"checkout\":{\"id\":\"co_1\"}}")
                .answer(200, "{\"checkout\":{\"status\":\"CANCELED\",\"cancel_reason\":\"TIMED_OUT\"}}")
                .answer(200, "{\"checkout\":{\"id\":\"co_2\"}}")
                .answer(200, "{\"checkout\":{\"status\":\"CANCELED\",\"cancel_reason\":\"BUYER_CANCELED\"}}");
        SquareTerminal term = immediate(t);
        assertEquals(TerminalResult.Status.FAILED,
                await(term.collect(new TerminalPaymentRequest(100, "USD"))).getStatus());
        assertEquals(TerminalResult.Status.CANCELED,
                await(term.collect(new TerminalPaymentRequest(100, "USD"))).getStatus());
    }

    @Test
    void aLostCreateIsRetriedWithTheSameKey() {
        ScriptedTransport t = new ScriptedTransport().drop().answer(503, "{}")
                .answer(200, "{\"checkout\":{\"id\":\"co_1\"}}")
                .answer(200, "{\"checkout\":{\"status\":\"COMPLETED\"}}");
        assertTrue(await(immediate(t).collect(new TerminalPaymentRequest(100, "USD"))).isApproved());
        assertEquals(t.sent.get(0).body, t.sent.get(1).body);
        assertEquals(t.sent.get(0).body, t.sent.get(2).body);
    }

    @Test
    void aCreateLostForGoodIsAnUnknownOutcome() {
        ScriptedTransport t = new ScriptedTransport().drop().drop().drop().drop();
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "USD")));
        assertTrue(e instanceof TerminalOutcomeUnknownException, String.valueOf(e));
    }

    @Test
    void aRefusedCreateIsAPlainError() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(400, "{\"errors\":[{\"code\":\"BAD\",\"detail\":\"Device offline\"}]}");
        Throwable e = failure(immediate(t).collect(new TerminalPaymentRequest(100, "USD")));
        assertEquals("Device offline", e.getMessage());
        assertFalse(e instanceof TerminalOutcomeUnknownException);
    }

    @Test
    void preAuthorizationCaptureReversalRefund() {
        ScriptedTransport t = new ScriptedTransport()
                .answer(200, "{\"checkout\":{\"id\":\"co_1\"}}")
                .answer(200, "{\"checkout\":{\"status\":\"COMPLETED\",\"payment_ids\":[\"pay_1\"]}}")
                .answer(200, "{\"payment\":{\"id\":\"pay_1\",\"status\":\"APPROVED\","
                        + "\"amount_money\":{\"amount\":500,\"currency\":\"USD\"}}}")
                .answer(200, "{\"payment\":{\"id\":\"pay_1\",\"status\":\"COMPLETED\"}}")
                .answer(200, "{\"payment\":{\"id\":\"pay_2\",\"status\":\"CANCELED\"}}")
                .answer(200, "{\"refund\":{\"id\":\"rf_1\",\"status\":\"PENDING\","
                        + "\"amount_money\":{\"amount\":200,\"currency\":\"USD\"}}}");
        SquareTerminal term = immediate(t);
        TerminalResult auth = await(term.collect(new TerminalPaymentRequest(500, "USD").setPreAuthorization(true)));
        assertTrue(auth.isApproved());
        assertTrue(t.sent.get(0).body.contains("\"autocomplete\":false"));
        assertTrue(await(term.capture("pay_1", 500, "USD")).isApproved());
        assertTrue(t.sent.get(3).url.endsWith("/v2/payments/pay_1/complete"));
        TerminalResult rev = await(term.reverse("pay_2"));
        assertTrue(rev.isApproved(), "a canceled payment is a reversal that went through");
        TerminalResult rf = await(term.refund(new TerminalRefundRequest(200, "USD").setOriginalTransactionId("pay_1")));
        assertTrue(rf.isApproved());
        assertEquals("rf_1", rf.getTransactionId());
        assertEquals(200, rf.getApprovedAmount());
        assertTrue(failure(term.refund(new TerminalRefundRequest(200, "USD")))
                instanceof UnsupportedOperationException);
    }

    @Test
    void lookupAndRefusedCashback() {
        ScriptedTransport t = new ScriptedTransport().answer(200, PAYMENT);
        SquareTerminal term = immediate(t);
        assertEquals("pay_1", await(term.lookup("pay_1")).getTransactionId());
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "USD").setCashbackAmount(10)))
                instanceof UnsupportedOperationException);
        assertEquals(1, t.sent.size());
    }

    @Test
    void oneCheckoutAtATime() {
        ScriptedTransport t = new ScriptedTransport().answer(200, "{\"checkout\":{\"id\":\"co_1\"}}");
        SquareTerminal term = new SquareTerminal("dev1", null) {
            @Override
            protected void schedule(int delay, Runnable task) {
                // never polls
            }
        };
        term.setTransport(t);
        term.collect(new TerminalPaymentRequest(100, "USD"));
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "USD"))) instanceof IllegalStateException);
        term.cancel();
        assertTrue(t.sent.get(1).url.endsWith("/v2/terminals/checkouts/co_1/cancel"));
    }
}
